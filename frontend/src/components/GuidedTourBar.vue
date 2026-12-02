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

      <p class="guided-description" data-testid="guided-tour-description">{{ stepDescription }}</p>

      <p
        v-if="step.id === 'create-offer' && suggestionVisible"
        class="guided-callout"
        role="status"
        data-testid="guided-tour-suggestion-callout"
      >{{ $t('guidedTour.steps.createOffer.suggestionHit') }}</p>

      <div v-if="quickAction" class="guided-quick-action">
        <button
          type="button"
          class="btn btn-primary btn-small"
          data-testid="guided-tour-quick-action"
          @click="quickAction.run"
        >{{ quickAction.label }}</button>
      </div>

      <div class="guided-footer">
        <button
          v-if="guidedTourState.stepIndex > 0 && !isDone"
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
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { firstVisible } from '../utils/tour.js'
import {
  GUIDED_TASK_COUNT,
  currentGuidedStep,
  guidedTourState,
  nextGuidedStep,
  openGuidedInvoice,
  openGuidedOffer,
  prevGuidedStep,
  stopGuidedTour,
  toggleGuidedCollapsed
} from '../utils/guidedTour.ts'

const TARGET_CLASS = 'billery-guided-target'
const { t } = useI18n()

const step = computed(() => currentGuidedStep())
const isDone = computed(() => step.value.id === 'done')
const suggestionVisible = ref(false)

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

const stepDescription = computed(() => {
  const articleName = guidedTourState.createdArticle?.name
  const serviceName = guidedTourState.createdService?.name
  switch (step.value.id) {
    case 'create-article':
      return t('guidedTour.steps.createArticle.description')
    case 'create-service':
      return articleName
        ? t('guidedTour.steps.createService.descriptionWithArticle', { article: articleName })
        : t('guidedTour.steps.createService.description')
    case 'create-offer':
      if (articleName && serviceName) {
        return t('guidedTour.steps.createOffer.descriptionWithNames', {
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

const quickAction = computed(() => {
  if (step.value.id === 'convert-to-invoice' && guidedTourState.createdOffer?.id) {
    return {
      label: t('guidedTour.openOffer'),
      run: () => openGuidedOffer()
    }
  }
  if (step.value.id === 'done' && guidedTourState.convertedInvoice?.id) {
    return {
      label: t('guidedTour.openInvoice'),
      run: () => openGuidedInvoice()
    }
  }
  return null
})

/** @type {Element | null} */
let highlightedElement = null
/** @type {MutationObserver | null} */
let domObserver = null
let rafId = 0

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
  const nextTarget = firstVisible(...step.value.targets) || null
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
  domObserver.observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style'] })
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
  () => [guidedTourState.active, guidedTourState.stepIndex],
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
  width: min(360px, calc(100vw - var(--space-8)));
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
  grid-template-columns: repeat(4, 1fr);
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

.guided-quick-action {
  display: flex;
  justify-content: flex-start;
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
  }
}
</style>
