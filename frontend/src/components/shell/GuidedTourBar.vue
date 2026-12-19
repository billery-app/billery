<template>
  <aside
    v-if="guidedTourState.active"
    class="guided-tour"
    :class="{ 'is-collapsed': guidedTourState.collapsed }"
    role="complementary"
    :aria-label="$t('guidedTour.regionLabel')"
    data-testid="guided-tour-bar"
  >
    <div class="guided-header">
      <div class="guided-progress">
        <span class="guided-badge" data-testid="guided-tour-progress">{{ progressLabel }}</span>
        <strong class="guided-title" data-testid="guided-tour-title">{{ stepTitle }}</strong>
      </div>
      <div class="guided-header-controls">
        <button
          type="button"
          class="guided-icon-btn"
          :aria-label="guidedTourState.collapsed ? $t('guidedTour.expand') : $t('guidedTour.collapse')"
          :aria-expanded="guidedTourState.collapsed ? 'false' : 'true'"
          data-testid="guided-tour-toggle"
          @click="toggleGuidedCollapsed"
        >{{ guidedTourState.collapsed ? '▴' : '▾' }}</button>
        <button
          type="button"
          class="guided-icon-btn"
          :aria-label="$t('guidedTour.close')"
          data-testid="guided-tour-close"
          @click="stopGuidedTour"
        >×</button>
      </div>
    </div>

    <div v-if="!guidedTourState.collapsed" class="guided-body">
      <ol class="guided-dots" :aria-label="$t('guidedTour.stepsLabel')">
        <li
          v-for="idx in GUIDED_TASK_COUNT"
          :key="idx"
          :class="[
            'guided-dot',
            {
              'is-done': guidedTourState.stepIndex >= idx,
              'is-current': guidedTourState.stepIndex === idx - 1
            }
          ]"
        />
      </ol>

      <p
        v-if="navigationHint"
        class="guided-nav-hint"
        data-testid="guided-tour-nav-hint"
      >{{ navigationHint }}</p>

      <p class="guided-description" data-testid="guided-tour-description">{{ stepDescription }}</p>

      <p
        v-if="step.id === 'create-offer' && suggestionVisible"
        class="guided-callout"
        role="status"
        data-testid="guided-tour-suggestion-callout"
      >{{ $t('guidedTour.steps.createOffer.suggestionHit') }}</p>

      <div
        v-if="isDone && hasRecordsToClean"
        class="guided-cleanup"
        data-testid="guided-tour-cleanup-panel"
      >
        <p class="guided-cleanup-heading">{{ $t('guidedTour.cleanup.heading') }}</p>
        <p class="guided-cleanup-hint">{{ $t('guidedTour.cleanup.hint') }}</p>
        <div class="guided-cleanup-list">
          <label v-if="hasDocumentsToClean" class="guided-check">
            <input v-model="cleanupSelection.documents" type="checkbox" data-testid="cleanup-documents" />
            <span>{{ documentsLabel }}</span>
          </label>
          <label v-if="guidedTourState.createdService?.id" class="guided-check">
            <input v-model="cleanupSelection.service" type="checkbox" data-testid="cleanup-service" />
            <span>{{ $t('guidedTour.cleanup.service', { name: guidedTourState.createdService.name || $t('catalog.columns.service') }) }}</span>
          </label>
          <label v-if="guidedTourState.createdArticle?.id" class="guided-check">
            <input v-model="cleanupSelection.article" type="checkbox" data-testid="cleanup-article" />
            <span>{{ $t('guidedTour.cleanup.article', { name: guidedTourState.createdArticle.name || $t('itemForm.article') }) }}</span>
          </label>
          <label v-if="guidedTourState.createdCustomer?.id" class="guided-check" :class="{ 'is-disabled': customerBlockedByDocuments }">
            <input
              v-model="cleanupSelection.customer"
              type="checkbox"
              :disabled="customerBlockedByDocuments"
              data-testid="cleanup-customer"
            />
            <span>{{ $t('guidedTour.cleanup.customer', { name: guidedTourState.createdCustomer.name || $t('dashboard.columns.customer') }) }}</span>
          </label>
          <label v-if="guidedTourState.createdOwner?.id" class="guided-check">
            <input v-model="cleanupSelection.owner" type="checkbox" data-testid="cleanup-owner" />
            <span>{{ $t('guidedTour.cleanup.owner', { name: guidedTourState.createdOwner.name || $t('settings.areas.owners.title') }) }}</span>
          </label>
        </div>
        <p v-if="guidedTourState.cleanupError" class="guided-cleanup-error" role="alert" data-testid="guided-tour-cleanup-error">
          {{ guidedTourState.cleanupError }}
        </p>
        <button
          type="button"
          class="btn btn-danger btn-small"
          :disabled="guidedTourState.cleaningUp || !anyCleanupSelected"
          data-testid="guided-tour-cleanup"
          @click="runCleanup"
        >{{ guidedTourState.cleaningUp ? $t('guidedTour.cleanup.deleting') : $t('guidedTour.cleanup.deleteButton') }}</button>
      </div>

      <p
        v-if="isDone && guidedTourState.cleanedUp && !hasRecordsToClean"
        class="guided-callout"
        role="status"
        data-testid="guided-tour-cleanup-done"
      >{{ $t('guidedTour.cleanup.done') }}</p>

      <div class="guided-footer">
        <button
          v-if="canGoBack"
          type="button"
          class="btn btn-secondary btn-small"
          data-testid="guided-tour-prev"
          @click="prevGuidedStep"
        >{{ $t('tour.previous') }}</button>
        <button
          v-if="!isDone"
          type="button"
          class="guided-skip-btn"
          data-testid="guided-tour-next"
          @click="nextGuidedStep"
        >{{ $t('guidedTour.skipStep') }}</button>
        <button
          v-else
          type="button"
          class="btn btn-primary btn-small"
          data-testid="guided-tour-done"
          @click="stopGuidedTour"
        >{{ $t('tour.done') }}</button>
      </div>
    </div>
  </aside>
</template>

<script setup>
import { computed, getCurrentInstance, inject, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { routeLocationKey } from 'vue-router'
import { firstVisible } from '../../utils/tour/tourStations.js'
import {
  GUIDED_TASK_COUNT,
  cleanupGuidedTourData,
  currentGuidedStep,
  guidedTourState,
  hasGuidedRecordsToClean,
  nextGuidedStep,
  prevGuidedStep,
  resolveGuidedTargetSelectors,
  stopGuidedTour,
  toggleGuidedCollapsed
} from '../../utils/tour/guidedTour.ts'

const TARGET_CLASS = 'billery-guided-target'
const { t } = useI18n()
const instance = getCurrentInstance()
const injectedRoute = inject(routeLocationKey, null)

const step = computed(() => currentGuidedStep())
const isDone = computed(() => step.value.id === 'done')
const canGoBack = computed(() => {
  if (isDone.value || guidedTourState.stepIndex <= 0) return false
  return !(guidedTourState.stepIndex === 1 && guidedTourState.ownerExistedBefore)
})

const currentPath = computed(() => {
  if (injectedRoute && typeof injectedRoute.path === 'string') return injectedRoute.path
  const mocked = instance?.appContext?.config?.globalProperties?.$route
  if (mocked && typeof mocked.path === 'string') return mocked.path
  return typeof window !== 'undefined' ? window.location.pathname : '/'
})

const activeTab = ref(/** @type {string | null} */ (null))
const suggestionVisible = ref(false)

const cleanupSelection = reactive({
  documents: true,
  service: true,
  article: true,
  customer: true,
  owner: false
})

const hasDocumentsToClean = computed(() =>
  Boolean(guidedTourState.convertedInvoice?.id || guidedTourState.createdOffer?.id)
)
const hasRecordsToClean = computed(() => hasGuidedRecordsToClean())
const customerBlockedByDocuments = computed(() => hasDocumentsToClean.value && !cleanupSelection.documents)

watch(customerBlockedByDocuments, blocked => {
  if (blocked) cleanupSelection.customer = false
})

watch(isDone, done => {
  if (done) {
    cleanupSelection.documents = hasDocumentsToClean.value
    cleanupSelection.service = Boolean(guidedTourState.createdService?.id)
    cleanupSelection.article = Boolean(guidedTourState.createdArticle?.id)
    cleanupSelection.customer = Boolean(guidedTourState.createdCustomer?.id)
    cleanupSelection.owner = false
  }
})

const anyCleanupSelected = computed(() =>
  Boolean(
    (hasDocumentsToClean.value && cleanupSelection.documents) ||
      (guidedTourState.createdService?.id && cleanupSelection.service) ||
      (guidedTourState.createdArticle?.id && cleanupSelection.article) ||
      (guidedTourState.createdCustomer?.id && cleanupSelection.customer) ||
      (guidedTourState.createdOwner?.id && cleanupSelection.owner)
  )
)

const documentsLabel = computed(() => {
  if (guidedTourState.convertedInvoice?.id && guidedTourState.createdOffer?.id) {
    return t('guidedTour.cleanup.offerAndInvoice')
  }
  if (guidedTourState.convertedInvoice?.id) {
    return t('guidedTour.cleanup.invoiceOnly')
  }
  return t('guidedTour.cleanup.offerOnly')
})

const progressLabel = computed(() =>
  isDone.value
    ? t('guidedTour.completedBadge')
    : t('guidedTour.stepProgress', {
        current: guidedTourState.stepIndex + 1,
        total: GUIDED_TASK_COUNT
      })
)

const stepTitle = computed(() => {
  switch (step.value.id) {
    case 'setup-owner':
      return t('guidedTour.steps.setupOwner.title')
    case 'create-customer':
      return t('guidedTour.steps.createCustomer.title')
    case 'create-article':
      return t('guidedTour.steps.createArticle.title')
    case 'create-service':
      return t('guidedTour.steps.createService.title')
    case 'create-offer':
      return t('guidedTour.steps.createOffer.title')
    case 'convert-to-invoice':
      return t('guidedTour.steps.convertToInvoice.title')
    default:
      return t('guidedTour.steps.done.title')
  }
})

const navigationHint = computed(() => {
  const path = currentPath.value
  const tab = activeTab.value
  switch (step.value.id) {
    case 'setup-owner':
      if (path === '/owners') return ''
      if (path === '/settings' || path === '/settings/group/company') return t('guidedTour.navHints.openOwnersCard')
      return t('guidedTour.navHints.openSettings')
    case 'create-customer':
      return path === '/customers' ? '' : t('guidedTour.navHints.openCustomers')
    case 'create-article':
      if (path !== '/articles-services') return t('guidedTour.navHints.openCatalog')
      return tab === 'articles' ? '' : t('guidedTour.navHints.switchToArticlesTab')
    case 'create-service':
      if (path !== '/articles-services') return t('guidedTour.navHints.openCatalog')
      return tab === 'services' ? '' : t('guidedTour.navHints.switchToServicesTab')
    case 'create-offer':
    case 'convert-to-invoice':
      if (path !== '/invoices') return t('guidedTour.navHints.openDocuments')
      return tab === 'offer' ? '' : t('guidedTour.navHints.switchToOffersTab')
    case 'done':
      if (!guidedTourState.convertedInvoice?.id) return ''
      if (path !== '/invoices') return t('guidedTour.navHints.openDocuments')
      return tab === 'invoice' ? '' : t('guidedTour.navHints.switchToInvoicesTab')
    default:
      return ''
  }
})

const stepDescription = computed(() => {
  const customerName = guidedTourState.createdCustomer?.name
  const articleName = guidedTourState.createdArticle?.name
  const serviceName = guidedTourState.createdService?.name
  switch (step.value.id) {
    case 'setup-owner':
      return t('guidedTour.steps.setupOwner.description')
    case 'create-customer':
      return t('guidedTour.steps.createCustomer.description')
    case 'create-article':
      return t('guidedTour.steps.createArticle.description')
    case 'create-service':
      return articleName
        ? t('guidedTour.steps.createService.descriptionWithArticle', { article: articleName })
        : t('guidedTour.steps.createService.description')
    case 'create-offer':
      if (articleName && serviceName) {
        return t('guidedTour.steps.createOffer.descriptionWithNames', {
          customer: customerName || t('guidedTour.steps.createOffer.anyCustomer'),
          article: articleName,
          service: serviceName
        })
      }
      if (articleName) {
        return t('guidedTour.steps.createOffer.descriptionWithArticle', { article: articleName })
      }
      return t('guidedTour.steps.createOffer.description')
    case 'convert-to-invoice':
      return t('guidedTour.steps.convertToInvoice.description')
    default:
      return t('guidedTour.steps.done.description')
  }
})

async function runCleanup() {
  await cleanupGuidedTourData({
    documents: cleanupSelection.documents,
    service: cleanupSelection.service,
    article: cleanupSelection.article,
    customer: !customerBlockedByDocuments.value && cleanupSelection.customer,
    owner: cleanupSelection.owner
  })
}

/** @type {Element | null} */
let highlightedElement = null
/** @type {MutationObserver | null} */
let domObserver = null
let rafId = 0

function readActiveTabFromDom() {
  const container = document.querySelector('[data-tour-active-tab]')
  return container ? container.getAttribute('data-tour-active-tab') : null
}

function clearHighlight() {
  if (highlightedElement) {
    highlightedElement.classList.remove(TARGET_CLASS)
    highlightedElement = null
  }
  suggestionVisible.value = false
}

function refreshHighlight() {
  if (!guidedTourState.active) {
    clearHighlight()
    return
  }
  activeTab.value = readActiveTabFromDom()
  const selectors = resolveGuidedTargetSelectors(step.value.id, currentPath.value, activeTab.value)
  const nextTarget = firstVisible(...selectors) || null
  if (highlightedElement && highlightedElement !== nextTarget) {
    highlightedElement.classList.remove(TARGET_CLASS)
  }
  if (nextTarget) {
    nextTarget.classList.add(TARGET_CLASS)
  }
  highlightedElement = nextTarget
  suggestionVisible.value = Boolean(firstVisible('[data-tour="item-suggestions"]'))
}

function scheduleRefresh() {
  if (rafId) return
  rafId = window.requestAnimationFrame(() => {
    rafId = 0
    refreshHighlight()
  })
}

function startObserving() {
  stopObserving()
  if (typeof MutationObserver === 'undefined' || !document.body) return
  domObserver = new MutationObserver(() => scheduleRefresh())
  domObserver.observe(document.body, {
    childList: true,
    subtree: true,
    attributes: true,
    attributeFilter: ['class', 'style', 'data-tour-active-tab']
  })
  refreshHighlight()
  nextTick(refreshHighlight)
}

function stopObserving() {
  if (domObserver) {
    domObserver.disconnect()
    domObserver = null
  }
  if (rafId) {
    window.cancelAnimationFrame(rafId)
    rafId = 0
  }
  clearHighlight()
}

watch(
  () => [guidedTourState.active, guidedTourState.stepIndex, currentPath.value],
  ([active]) => {
    if (active) {
      startObserving()
    } else {
      stopObserving()
    }
  },
  { immediate: true }
)

onBeforeUnmount(stopObserving)
</script>

<style scoped>
.guided-tour {
  position: fixed;
  right: var(--space-4);
  bottom: var(--space-4);
  z-index: calc(var(--z-modal-nested) + 20);
  width: min(380px, calc(100vw - var(--space-8)));
  max-height: calc(100dvh - var(--space-8));
  overflow-y: auto;
  background: var(--color-surface);
  color: var(--color-text);
  border: 1px solid var(--color-primary-border);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-xl);
  padding: var(--space-4);
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.guided-tour.is-collapsed {
  gap: 0;
  padding: var(--space-2) var(--space-3);
}

.guided-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
}

.guided-progress {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.guided-badge {
  display: inline-flex;
  align-self: flex-start;
  padding: 2px var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--color-primary-soft);
  color: var(--color-primary-hover);
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-semibold);
}

.guided-title {
  font-size: var(--font-size-md);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
  line-height: 1.3;
}

.guided-header-controls {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  flex: 0 0 auto;
}

.guided-icon-btn {
  border: 1px solid var(--color-border);
  background: var(--color-surface);
  color: var(--color-text-muted);
  border-radius: var(--radius-sm);
  width: 26px;
  height: 26px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: var(--font-size-md);
  line-height: 1;
}

.guided-icon-btn:hover,
.guided-icon-btn:focus-visible {
  background: var(--color-surface-subtle);
  color: var(--color-text);
}

.guided-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.guided-dots {
  list-style: none;
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: var(--space-1);
  margin: 0;
  padding: 0;
}

.guided-dot {
  height: 4px;
  border-radius: var(--radius-sm);
  background: var(--color-border);
}

.guided-dot.is-current {
  background: var(--color-primary);
}

.guided-dot.is-done {
  background: var(--color-success);
}

.guided-nav-hint {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-primary-soft);
  color: var(--color-primary-hover);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
}

.guided-description {
  margin: 0;
  font-size: var(--font-size-sm);
  color: var(--color-text-strong);
  line-height: 1.45;
}

.guided-callout {
  margin: 0;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-success-soft);
  color: var(--color-success-hover);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-medium);
}

.guided-cleanup {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
}

.guided-cleanup-heading {
  margin: 0;
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
}

.guided-cleanup-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  color: var(--color-text-muted);
  line-height: 1.4;
}

.guided-cleanup-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.guided-check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--font-size-sm);
  color: var(--color-text-strong);
  cursor: pointer;
}

.guided-check.is-disabled {
  color: var(--color-text-subtle);
  cursor: not-allowed;
}

.guided-cleanup-error {
  margin: 0;
  padding: var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--color-danger-soft);
  color: var(--color-danger);
  font-size: var(--font-size-xs);
}

.guided-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.guided-skip-btn {
  margin-left: auto;
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  font-size: var(--font-size-sm);
  cursor: pointer;
  padding: var(--space-1) var(--space-2);
}

.guided-skip-btn:hover,
.guided-skip-btn:focus-visible {
  color: var(--color-text);
  text-decoration: underline;
}

@media (max-width: 760px) {
  .guided-tour {
    left: var(--space-3);
    right: var(--space-3);
    bottom: calc(74px + env(safe-area-inset-bottom, 0px));
    width: auto;
    max-height: 55dvh;
  }
}
</style>
