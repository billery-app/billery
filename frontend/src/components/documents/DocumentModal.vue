<template>
  <div v-if="visible" class="modal-backdrop document-modal" @click.self="cancel">
    <div class="modal-panel wide">
      <h2>{{ modalTitle }}</h2>
      <form
        class="modal-form"
        @submit.prevent="submit"
        @focusin="keyboardZoom.onFieldFocus"
        @focusout="keyboardZoom.onFieldBlur"
      >
        <div class="scroll-container">
        <div class="form-row">
          <div class="form-group customer-group">
            <label>{{ $t('view.customer') }}</label>
            <div class="customer-select-row">
              <CustomerPicker v-model="form.customerId" v-model:customer="selectedCustomer" />
              <button type="button" class="btn btn-small btn-success" :title="$t('docForm.newCustomer')" @click="showCreateCustomer = true">+</button>
            </div>
          </div>
          <div class="form-group">
            <label>{{ $t('docForm.number') }}</label>
            <input v-model="form.invoiceNumber" readonly :placeholder="numberPlaceholder" class="invoice-number-preview" />
          </div>
        </div>
        <div class="form-row">
          <div class="form-group">
            <label>{{ $t('view.date') }}</label>
            <input v-model="form.invoiceDate" type="date" required />
          </div>
          <div class="form-group">
            <label>{{ $t('convert.dueDate') }}</label>
            <input v-model="form.dueDate" type="date" />
          </div>
        </div>
        <div class="form-row">
          <div class="form-group">
            <label>{{ $t('view.serviceDate') }}<span v-if="isInvoiceDocument" class="required-hint"> {{ $t('docForm.requiredToIssue') }}</span></label>
            <input v-model="form.workStartDate" type="date" />
          </div>
          <div v-if="showWorkEndDate" class="form-group">
            <label>{{ $t('docForm.serviceEnd') }}</label>
            <div class="date-with-toggle">
              <input v-model="form.workEndDate" type="date" />
              <button type="button" class="btn btn-small btn-danger" :title="$t('docForm.removePeriod')" @click="showWorkEndDate = false">&times;</button>
            </div>
          </div>
          <div v-else class="form-group">
            <label>&nbsp;</label>
            <button type="button" class="btn btn-small btn-secondary" @click="showWorkEndDate = true">{{ $t('docForm.addPeriod') }}</button>
          </div>
        </div>
        <div class="form-group">
          <label>{{ $t('docForm.notes') }}</label>
          <textarea
            v-model="form.notes"
            class="document-notes-input"
          ></textarea>
        </div>
        <div class="form-row">
          <div class="form-group">
            <label>{{ $t('docForm.taxation') }}</label>
            <span v-if="isKleinunternehmer" class="tax-info" data-testid="small-business-info">
              {{ $t('docForm.smallBusiness') }}
            </span>
            <select v-else v-model="form.taxTreatment" data-testid="tax-treatment">
              <option v-for="treatment in TAX_TREATMENTS" :key="treatment.value" :value="treatment.value">{{ treatment.label }}</option>
            </select>
          </div>
          <div v-if="!isKleinunternehmer && form.taxTreatment === 'TAX_EXEMPT'" class="form-group">
            <label>{{ $t('docForm.exemptionReason') }}</label>
            <input v-model="form.taxExemptionReason" :placeholder="$t('docForm.exemptionPlaceholder')" />
          </div>
        </div>

        <div class="layout-section">
          <details class="layout-details">
            <summary>{{ $t('docForm.layout') }}</summary>
            <div class="layout-body">
              <div class="layout-row">
                <label>
                  <input
                    type="radio"
                    name="layout-mode"
                    value="default"
                    :checked="form.templateId === null"
                    @change="onLayoutModeDefault"
                  />
                  {{ $t('docForm.defaultTemplate') }}
                </label>
              </div>
              <div class="layout-row">
                <label>
                  <input
                    type="radio"
                    name="layout-mode"
                    value="pick"
                    :checked="form.templateId !== null"
                    @change="onLayoutModePick"
                  />
                  {{ $t('docForm.savedTemplate') }}
                </label>
                <select
                  v-model="form.templateId"
                  :disabled="layoutMode !== 'pick'"
                  @change="onTemplatePicked"
                >
                  <option :value="null" disabled>{{ $t('docForm.chooseTemplate') }}</option>
                  <option v-for="tpl in availableTemplates" :key="tpl.id" :value="tpl.id">
                    {{ tpl.name }}{{ tpl.isDefault ? ` (${$t('templates.default')})` : '' }}
                  </option>
                </select>
              </div>
              <div class="layout-row">
                <button
                  type="button"
                  class="btn btn-secondary"
                  :disabled="!canCustomize"
                  :title="customizeTooltip"
                  @click="openCustomize"
                >
                  {{ $t('docForm.customize') }}
                </button>
                <small v-if="!canCustomize" class="layout-hint">{{ customizeHint }}</small>
                <small v-else-if="form.templateId" class="layout-hint">
                  {{ $t('docForm.currentOwn', { id: form.templateId }) }}
                </small>
              </div>
            </div>
          </details>
        </div>

        <div class="items-section" data-tour="doc-item-selector">
          <div class="items-header">
            <h3>{{ $t('view.items') }}</h3>
            <div class="item-type-tabs">
              <button type="button" :class="['tab', itemTypeTab === 'articles' ? 'active' : '']" @click="itemTypeTab = 'articles'">{{ $t('catalog.articles') }}</button>
              <button type="button" :class="['tab', itemTypeTab === 'services' ? 'active' : '']" @click="itemTypeTab = 'services'">{{ $t('catalog.services') }}</button>
            </div>
          </div>

          <div v-if="itemTypeTab === 'articles'" class="item-selector">
            <div class="selector-row">
              <select v-model="selectedArticleId" data-testid="article-select" @change="onArticleSelect">
                <option value="">{{ $t('items.chooseArticle') }}</option>
                <optgroup v-if="articleSelectorGroups.suggested.length" :label="$t('items.suggestedGroup')">
                  <option v-for="a in articleSelectorGroups.suggested" :key="`s-${a.id}`" :value="a.id">{{ a.name }} ({{ formatCurrency(a.salesPrice) }})</option>
                </optgroup>
                <optgroup v-if="articleSelectorGroups.suggested.length && articleSelectorGroups.other.length" :label="$t('items.otherArticlesGroup')">
                  <option v-for="a in articleSelectorGroups.other" :key="a.id" :value="a.id">{{ a.name }} ({{ formatCurrency(a.salesPrice) }})</option>
                </optgroup>
                <template v-else-if="!articleSelectorGroups.suggested.length">
                  <option v-for="a in articleSelectorGroups.other" :key="a.id" :value="a.id">{{ a.name }} ({{ formatCurrency(a.salesPrice) }})</option>
                </template>
              </select>
              <button type="button" class="btn btn-small btn-success" :title="$t('docForm.newArticle')" @click="showCreateArticle = true">+</button>
            </div>
            <div v-if="selectedArticle" class="selected-item-preview">
              <span>{{ selectedArticle.name }} - {{ selectedArticle.description }}</span>
              <button type="button" class="btn btn-small btn-primary" data-testid="add-selected-article" @click="addSelectedArticle">{{ $t('items.add') }}</button>
            </div>
          </div>

          <div v-if="itemTypeTab === 'services'" class="item-selector">
            <div class="selector-row">
              <select v-model="selectedServiceId" data-testid="service-select" @change="onServiceSelect">
                <option value="">{{ $t('items.chooseService') }}</option>
                <optgroup v-if="serviceSelectorGroups.suggested.length" :label="$t('items.suggestedGroup')">
                  <option v-for="s in serviceSelectorGroups.suggested" :key="`s-${s.id}`" :value="s.id">{{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}</option>
                </optgroup>
                <optgroup v-if="serviceSelectorGroups.suggested.length && serviceSelectorGroups.other.length" :label="$t('items.otherServicesGroup')">
                  <option v-for="s in serviceSelectorGroups.other" :key="s.id" :value="s.id">{{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}</option>
                </optgroup>
                <template v-else-if="!serviceSelectorGroups.suggested.length">
                  <option v-for="s in serviceSelectorGroups.other" :key="s.id" :value="s.id">{{ s.name }} {{ $t('items.perHour', { rate: formatCurrency(s.hourlyRate) }) }}</option>
                </template>
              </select>
              <button type="button" class="btn btn-small btn-success" :title="$t('docForm.newService')" @click="showCreateService = true">+</button>
            </div>
            <div v-if="selectedService" class="selected-item-preview">
              <span>{{ selectedService.name }} - {{ selectedService.description }}</span>
              <button type="button" class="btn btn-small btn-primary" data-testid="add-selected-service" @click="addSelectedService">{{ $t('items.add') }}</button>
            </div>
          </div>
        </div>

        <div v-for="(item, index) in form.items" :key="item._key || index" class="items-tree">
          <InvoiceItemRow
            :item="item"
            :parent-array="form.items"
            :index="Number(index)"
            :articles="articles"
            :services="services"
            :all-items="form.items"
            :dismissed-suggestions="dismissedSuggestions"
            :depth="0"
            :max-depth="2"
            :show-tax-rate="showTaxRates"
            @dismiss-suggestion="dismissSuggestion"
          />
        </div>

        <div v-if="form.items.length" class="totals-summary" data-testid="totals-summary">
          <div class="total-line">
            <span>{{ $t('documents.columns.net') }}</span><span>{{ formatAmount(vat.net) }}</span>
          </div>
          <div v-for="group in vatLines" :key="group.rate" class="total-line">
            <span>{{ vatLines.length > 1 ? $t('docForm.vatOn', { rate: formatRate(group.rate), net: formatAmount(group.net) }) : $t('docForm.vat', { rate: formatRate(group.rate) }) }}</span>
            <span>{{ formatAmount(group.tax) }}</span>
          </div>
          <div class="total-line gross">
            <span>{{ $t('catalog.columns.total') }}</span><span>{{ formatAmount(vat.gross) }}</span>
          </div>
          <p v-if="taxNote" class="tax-note">{{ taxNote }}</p>
        </div>

        </div>
        <div class="form-actions">
          <button type="submit" class="btn btn-primary" data-tour="doc-save">{{ $t('common.save') }}</button>
          <button type="button" class="btn btn-secondary" @click="cancel">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>

    <CustomerCreateModal
      v-model:visible="showCreateCustomer"
      @created="onCustomerCreated"
    />

    <div v-if="showCreateArticle" class="modal-backdrop" @click.self="showCreateArticle = false">
      <div class="modal-panel">
        <h2>{{ $t('catalog.newArticle') }}</h2>
        <form @submit.prevent="createArticleInline">
          <div class="form-group">
            <label>{{ $t('catalog.form.name') }}</label>
            <input v-model="articleForm.name" required />
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.description') }}</label>
            <textarea v-model="articleForm.description"></textarea>
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.unit') }}</label>
            <input v-model="articleForm.unit" :placeholder="$t('itemForm.articleUnitPlaceholder')" />
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.purchasePrice') }}</label>
            <input v-model="articleForm.purchasePrice" type="number" step="0.01" />
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.salesPrice') }}</label>
            <input v-model="articleForm.salesPrice" type="number" step="0.01" required />
          </div>
          <div class="form-actions">
            <button type="submit" class="btn btn-primary">{{ $t('docForm.createArticle') }}</button>
            <button type="button" class="btn btn-secondary" @click="showCreateArticle = false">{{ $t('common.cancel') }}</button>
          </div>
        </form>
      </div>
    </div>

    <div v-if="showCreateService" class="modal-backdrop" @click.self="showCreateService = false">
      <div class="modal-panel">
        <h2>{{ $t('catalog.newService') }}</h2>
        <form @submit.prevent="createServiceInline">
          <div class="form-group">
            <label>{{ $t('catalog.form.name') }}</label>
            <input v-model="serviceForm.name" required />
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.description') }}</label>
            <textarea v-model="serviceForm.description"></textarea>
          </div>
          <div class="form-group">
            <label>{{ $t('itemForm.hourlyRate') }}</label>
            <input v-model="serviceForm.hourlyRate" type="number" step="0.01" required />
          </div>
          <div v-if="equipmentList.length" class="form-group">
            <label>{{ $t('itemForm.linkedEquipment') }}</label>
            <select v-model="serviceForm.equipmentId">
              <option :value="null">{{ $t('itemForm.noEquipment') }}</option>
              <option v-for="eq in equipmentList" :key="eq.id" :value="eq.id">{{ eq.name }}</option>
            </select>
          </div>
          <div class="form-actions">
            <button type="submit" class="btn btn-primary">{{ $t('docForm.createService') }}</button>
            <button type="button" class="btn btn-secondary" @click="showCreateService = false">{{ $t('common.cancel') }}</button>
          </div>
        </form>
      </div>
    </div>

    <div v-if="showTemplateEditor" class="modal-backdrop template-editor-modal" @click.self="onBackdropClick">
      <div class="template-editor-container">
        <TemplateEditor
          ref="editorRef"
          :template="editingCustomTemplate"
          :live-data="editingLiveData"
          @save="onCustomTemplateSaved"
          @cancel="closeTemplateEditor"
        />
      </div>
    </div>

  </div>
</template>

<script setup>
import { showToast } from '../../composables/useToast.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import { formatCurrency } from '../../utils/format.ts'
import { useI18n } from 'vue-i18n'
import { ref, computed, watch } from 'vue'
import invoiceAPI from '../../services/api/invoiceService.js'
import articleAPI from '../../services/api/articleService.js'
import customerAPI from '../../services/api/customerService.js'
import equipmentAPI from '../../services/api/equipmentService.js'
import ownerAPI from '../../services/api/ownerService.js'
import templateAPI from '../../services/api/templateService.js'
import InvoiceItemRow from './InvoiceItemRow.vue'
import CustomerCreateModal from '../masterdata/CustomerCreateModal.vue'
import CustomerPicker from '../masterdata/CustomerPicker.vue'
import TemplateEditor from '../editor/TemplateEditor.vue'
import { useDocumentType } from '../../composables/useDocumentType.js'
import { DRAFT, CANCELLED, CONVERTED, isCancelled, isDraft } from '../../utils/documents/documentStatus.ts'
import { INVOICE, OFFER, isInvoice, isBookkeepingRecord } from '../../data/documentTypes.ts'
import { buildPreviewVariables, buildLineItemsData } from '../../utils/template/invoiceVariables.ts'
import { TAX_TREATMENTS, SMALL_BUSINESS, calculateVat, chargesVat, legalNote, formatRate } from '../../utils/documents/vat.ts'
import { linkedCatalogIds, partitionCatalogByIds } from '../../utils/documents/itemSuggestions.ts'
import { useMobileKeyboardZoom } from '../../composables/useMobileKeyboardZoom.ts'

const { t } = useI18n()

const { documentFormTitle } = useDocumentType()

const props = defineProps({
  visible: Boolean,
  articles: {
    type: /** @type {import('vue').PropType<import('@/types.js').CatalogArticle[]>} */ (Array),
    default: () => []
  },
  services: {
    type: /** @type {import('vue').PropType<import('@/types.js').CatalogService[]>} */ (Array),
    default: () => []
  },
  invoice: {
    type: Object,
    default: null
  },
  convertFromOffer: {
    type: Boolean,
    default: false
  },
  convertFromCostCalc: {
    type: Boolean,
    default: false
  },
  documentType: {
    type: Number,
    default: 1
  },
  initialCustomerId: {
    type: Number,
    default: null
  }
})

const emit = defineEmits(['update:visible', 'created', 'updated', 'reload-articles', 'reload-services'])

// The customer chosen in the picker; also the cache of the live preview (no customer list loaded).
const selectedCustomer = ref(null)

const keyboardZoom = useMobileKeyboardZoom(() => props.visible)

const isEditMode = computed(() => !!props.invoice)

const currentTypeId = computed(() => props.invoice?.documentTypeId || props.documentType)

// The type the saved document will have (an offer being converted becomes an invoice).
const targetTypeId = computed(() =>
  props.convertFromOffer ? INVOICE : props.convertFromCostCalc ? OFFER : currentTypeId.value
)

const isInvoiceDocument = computed(() => isInvoice(targetTypeId.value))

// Invoice drafts get their number when they are issued (no gaps from deleted drafts).
const numberPlaceholder = computed(() => {
  if (isInvoiceDocument.value && (!isEditMode.value || isDraft(props.invoice?.documentStatusId)
      || props.convertFromOffer)) {
    return t('docForm.numberOnIssue')
  }
  return isEditMode.value ? '' : t('docForm.numberAuto')
})

/** "Neues Angebot" when creating, "Angebot bearbeiten" when editing. */
const modalTitle = computed(() => documentFormTitle(currentTypeId.value, isEditMode.value))

const form = ref(/** @type {Record<string, any>} */ ({
  customerId: '',
  invoiceNumber: '',
  invoiceDate: new Date().toISOString().split('T')[0],
  dueDate: '',
  workStartDate: '',
  workEndDate: '',
  notes: '',
  documentStatusId: DRAFT,
  documentTypeId: INVOICE,
  items: [],
  templateId: null,
  taxTreatment: 'STANDARD',
  taxExemptionReason: ''
}))

const itemTypeTab = ref('articles')
const selectedArticleId = ref(/** @type {number|''} */ (''))
const selectedArticle = ref(null)
const selectedServiceId = ref(/** @type {number|''} */ (''))
const selectedService = ref(null)
const dismissedSuggestions = ref(/** @type {string[]} */ ([]))
const showWorkEndDate = ref(false)

const articleSelectorGroups = computed(() =>
  partitionCatalogByIds(
    props.articles,
    linkedCatalogIds(form.value.items, props.articles, props.services, 'article', dismissedSuggestions.value)
  )
)

const serviceSelectorGroups = computed(() =>
  partitionCatalogByIds(
    props.services,
    linkedCatalogIds(form.value.items, props.articles, props.services, 'service', dismissedSuggestions.value)
  )
)

function dismissSuggestion(key) {
  if (!dismissedSuggestions.value.includes(key)) {
    dismissedSuggestions.value = [...dismissedSuggestions.value, key]
  }
}

const equipmentList = ref([])

const showCreateCustomer = ref(false)
const showCreateArticle = ref(false)
const showCreateService = ref(false)

const isKleinunternehmer = ref(false)

// A Kleinunternehmer always invoices under § 19 UStG; the server enforces the same rule.
const effectiveTreatment = computed(() =>
  isKleinunternehmer.value ? SMALL_BUSINESS : (form.value.taxTreatment || 'STANDARD')
)
const showTaxRates = computed(() => chargesVat(effectiveTreatment.value))
// Display only: the server recomputes the amounts with the same rules.
const vat = computed(() => calculateVat(form.value.items, effectiveTreatment.value))
const vatLines = computed(() => (showTaxRates.value ? vat.value.groups : []))
const taxNote = computed(() => legalNote(effectiveTreatment.value, form.value.taxExemptionReason))

function formatAmount(amount) {
  return formatCurrency(amount ?? 0)
}

// === Per-document layout override state ===
const availableTemplates = ref([])
const showTemplateEditor = ref(false)
const editingCustomTemplate = ref(null)
const editingLiveData = ref(null)
// True when the user clicked "Customize…" on a document that has no override yet. The editor's
// save handler will create the per-document clone + persist template_id only on save. False when
// the document already has an override; the editor saves back to the existing row.
const editingIsNewOverride = ref(false)
const editorRef = ref(null)

const layoutMode = computed(() => (form.value.templateId === null ? 'default' : 'pick'))
// "Customize" is only allowed for documents that have been saved at least once. Without a server
// id, there's no row in the database to attach a clone to.
const canCustomize = computed(() => isEditMode.value && !!props.invoice?.id)
const customizeTooltip = computed(() =>
  canCustomize.value
    ? t('docForm.customizeTooltip')
    : t('docForm.saveFirst')
)
const customizeHint = computed(() =>
  canCustomize.value
    ? ''
    : t('docForm.saveFirstHint')
)

async function loadOwnerSettings() {
  try {
    const response = await ownerAPI.getPrimaryOwner()
    isKleinunternehmer.value = response.data?.smallBusiness === true
  } catch {
    isKleinunternehmer.value = false
  }
}

const articleForm = ref(/** @type {Record<string, any>} */ ({ name: '', description: '', unit: 'Stk', purchasePrice: 0, salesPrice: 0 }))
const serviceForm = ref({ name: '', description: '', hourlyRate: 0, equipmentId: null })


watch(() => props.visible, async (newVal) => {
  if (newVal) {
    await loadOwnerSettings()
    try {
      const eqResponse = await equipmentAPI.getAll()
      equipmentList.value = eqResponse.data
    } catch {
      equipmentList.value = []
    }

    itemTypeTab.value = 'articles'
    selectedArticleId.value = ''
    selectedArticle.value = null
    selectedServiceId.value = ''
    selectedService.value = null
    dismissedSuggestions.value = []

    if (props.invoice) {
      const isConverting = props.convertFromOffer || props.convertFromCostCalc
      form.value = {
        customerId: props.invoice.customerId,
        invoiceNumber: isConverting || (isBookkeepingRecord(props.invoice.documentTypeId)
          && isDraft(props.invoice.documentStatusId)) ? '' : (props.invoice.invoiceNumber || ''),
        invoiceDate: isConverting ? new Date().toISOString().split('T')[0] : props.invoice.invoiceDate,
        dueDate: props.invoice.dueDate || '',
        workStartDate: props.invoice.workStartDate || '',
        workEndDate: props.invoice.workEndDate || '',
        notes: props.invoice.notes || '',
        documentStatusId: isConverting ? DRAFT : (props.invoice.documentStatusId || DRAFT),
        documentTypeId: props.invoice.documentTypeId,
        items: props.invoice.items ? props.invoice.items.map(mapApiItemToLocal) : [],
        parentOfferId: props.convertFromOffer ? props.invoice.id : null,
        parentCostCalcId: props.convertFromCostCalc ? props.invoice.id : null,
        templateId: props.invoice.templateId ?? null,
        taxTreatment: props.invoice.taxTreatment === SMALL_BUSINESS
          ? 'STANDARD'
          : (props.invoice.taxTreatment || 'STANDARD'),
        taxExemptionReason: props.invoice.taxExemptionReason || ''
      }
      showWorkEndDate.value = !!props.invoice.workEndDate
    } else {
      form.value = {
        customerId: props.initialCustomerId || '',
        invoiceNumber: '',
        invoiceDate: new Date().toISOString().split('T')[0],
        dueDate: '',
        workStartDate: '',
        workEndDate: '',
        notes: '',
        documentStatusId: DRAFT,
        documentTypeId: props.documentType,
        items: [],
        templateId: null,
        taxTreatment: 'STANDARD',
        taxExemptionReason: ''
      }
      showWorkEndDate.value = false
      if (!isInvoice(props.documentType)) {
        fetchNextInvoiceNumber()
      }
    }

    await loadAvailableTemplates()
  } else {
    keyboardZoom.reset()
  }
})

async function fetchNextInvoiceNumber() {
  try {
    const dt = form.value.documentTypeId || props.documentType
    const response = await invoiceAPI.getNextInvoiceNumber(dt)
    form.value.invoiceNumber = response.data
  } catch (err) {
    console.warn('Failed to fetch next invoice number:', err)
  }
}

async function loadAvailableTemplates() {
  const dt = currentTypeId.value
  if (!dt) {
    availableTemplates.value = []
    return
  }
  try {
    const response = await templateAPI.getTemplatesByDocumentType(dt)
    availableTemplates.value = response.data || []
  } catch (e) {
    console.warn('Failed to load templates for picker:', e)
    availableTemplates.value = []
  }
}

async function onLayoutModeDefault() {
  // Guard A: if the document already has a per-document override, the radio
  // click is about to silently discard the user's customisation. Confirm
  // first. If the user cancels, revert to the override so the radio state
  // reflects the actual server state.
  if (props.invoice?.templateId != null) {
    if (!await askConfirm(t('docForm.confirmRemoveOwn'))) {
      form.value.templateId = props.invoice.templateId
      return
    }
  }
  form.value.templateId = null
}

function onLayoutModePick() {
  // If switching into "pick" without a selection, prefill with the first available template so the
  // select isn't stuck on the disabled "Vorlage auswählen…" placeholder.
  if (form.value.templateId === null && availableTemplates.value.length > 0) {
    form.value.templateId = availableTemplates.value[0].id
  }
}

function onTemplatePicked() {
  // No-op for now; v-model handles the assignment. Kept for symmetry with onLayoutModeDefault.
}

async function openCustomize() {
  if (!canCustomize.value) {
    return
  }
  // Step 1: pick the template the editor should open against. Two cases:
  //   (a) the document already has a per-document override — re-open the
  //       editor on the existing clone (no new row is created);
  //   (b) the document has no override — open the editor on the document's
  //       type default as a draft. The clone + template_id association is
  //       created on save (see onCustomTemplateSaved); cancelling the
  //       editor leaves the document untouched.
  let sourceTemplate
  let isNewOverride
  if (form.value.templateId) {
    try {
      const response = await templateAPI.getTemplate(form.value.templateId)
      sourceTemplate = response.data
    } catch (e) {
      console.error('Failed to load override template:', e)
      showToast(t('docForm.ownLoadFailed', { reason: e.message }), { kind: 'error' })
      return
    }
    isNewOverride = false
  } else {
    try {
      const response = await templateAPI.getDefaultTemplate(currentTypeId.value)
      sourceTemplate = response.data
    } catch (e) {
      console.error('Failed to load type default:', e)
      showToast(t('docForm.defaultLoadFailed', { reason: e.message }), { kind: 'error' })
      return
    }
    isNewOverride = true
  }
  editingCustomTemplate.value = sourceTemplate
  editingIsNewOverride.value = isNewOverride
  // Build the live preview data from the actual document: customer (cached
  // or fetched), invoice, and line items. The editor merges these on top
  // of SAMPLE_DATA so the preview shows the real values for the variables
  // we care about. Other fields (bank, kleinunternehmer_hinweis, etc.)
  // stay on the SAMPLE_DATA fallback.
  const liveData = await buildLivePreviewData(props.invoice, selectedCustomer.value ? [selectedCustomer.value] : [])
  editingLiveData.value = liveData
  showTemplateEditor.value = true
}

async function buildLivePreviewData(invoice, cachedCustomers) {
  const customerId = invoice.customerId
  let customer = null
  if (cachedCustomers && Array.isArray(cachedCustomers)) {
    customer = cachedCustomers.find(c => Number(c.id) === Number(customerId)) || null
  }
  if (!customer && customerId) {
    try {
      const response = await customerAPI.getCustomer(customerId)
      customer = response.data
    } catch (e) {
      console.warn('Failed to load customer for live preview:', e)
      customer = null
    }
  }
  const { variables, totals } = buildPreviewVariables({ invoice, customer })
  return {
    variables,
    totals,
    items: buildLineItemsData(invoice.items || []),
    // Lets the editor's "PDF-Vorschau" render this document on the server.
    invoiceId: invoice.id || null
  }
}

function closeTemplateEditor() {
  showTemplateEditor.value = false
  editingCustomTemplate.value = null
  editingLiveData.value = null
  editingIsNewOverride.value = false
}

function onBackdropClick() {
  const editor = editorRef.value
  if (editor && typeof editor.requestClose === 'function') {
    editor.requestClose()
  } else {
    closeTemplateEditor()
  }
}

async function onCustomTemplateSaved(savedTemplate) {
  if (!savedTemplate) {
    closeTemplateEditor()
    return
  }
  try {
    if (editingIsNewOverride.value) {
      // The user has not yet committed to a per-document override; the
      // clone row doesn't exist yet. Create it in a single call with the
      // editor's draft applied to the source's content. The endpoint
      // persists template_id and regenerates the snapshot server-side,
      // so the new id is immediately effective at PDF download time.
      const response = await templateAPI.cloneForDocument(
        props.invoice.id,
        editingCustomTemplate.value.id,
        savedTemplate
      )
      form.value.templateId = response.data.id
    } else if (form.value.templateId != null) {
      // Editing an existing per-document override. The clone's id is
      // already owned by form.value.templateId; just forward the
      // editor's edits to updateTemplate. The editor's save event
      // carries a form with no id of its own — the URL path parameter
      // is the source of truth.
      // (Bug found 2026-06-20: the previous handler only re-fetched
      // the template and never called updateTemplate, so the editor's
      // edits were silently dropped.)
      await templateAPI.updateTemplate(form.value.templateId, savedTemplate)
    }
  } catch (e) {
    console.error('Failed to save custom template:', e)
    showToast(t('docForm.ownSaveFailed', { reason: e.message }), { kind: 'error' })
  }
  closeTemplateEditor()
}

function onArticleSelect() {
  selectedArticle.value = props.articles.find(a => a.id === selectedArticleId.value)
}

function onServiceSelect() {
  selectedService.value = props.services.find(s => s.id === selectedServiceId.value)
}

function addSelectedArticle() {
  if (selectedArticle.value) {
    form.value.items.push({
      _key: generateItemKey(),
      itemType: 'article',
      itemId: selectedArticle.value.id,
      itemName: selectedArticle.value.name,
      itemDescription: selectedArticle.value.description,
      quantity: 1,
      unitPrice: selectedArticle.value.salesPrice,
      unit: selectedArticle.value.unit || 'Stk',
      taxRate: Number(selectedArticle.value.taxRate ?? 19),
      totalPrice: selectedArticle.value.salesPrice,
      children: []
    })
    selectedArticleId.value = ''
    selectedArticle.value = null
  }
}

function addSelectedService() {
  if (selectedService.value) {
    form.value.items.push({
      _key: generateItemKey(),
      itemType: 'service',
      itemId: selectedService.value.id,
      itemName: selectedService.value.name,
      itemDescription: selectedService.value.description,
      quantity: 1,
      unitPrice: selectedService.value.hourlyRate,
      unit: selectedService.value.unit || 'Std',
      taxRate: Number(selectedService.value.taxRate ?? 19),
      totalPrice: selectedService.value.hourlyRate,
      children: []
    })
    selectedServiceId.value = ''
    selectedService.value = null
  }
}

function mapApiItemToLocal(item) {
  const unitPrice = item.unitPrice ? Number(item.unitPrice) : 0
  const quantity = item.quantity || 0
  return {
    _key: generateItemKey(),
    id: item.id,
    itemType: item.itemType,
    itemId: item.itemId,
    itemName: item.itemName,
    itemDescription: item.itemDescription,
    quantity,
    unitPrice,
    unit: item.unit,
    taxRate: item.taxRate !== null && item.taxRate !== undefined ? Number(item.taxRate) : 19,
    totalPrice: item.totalPrice ? Number(item.totalPrice) : quantity * unitPrice,
    parentItemId: item.parentItemId || null,
    children: Array.isArray(item.children) ? item.children.map(mapApiItemToLocal) : []
  }
}

let _itemKeyCounter = 0
function generateItemKey() {
  _itemKeyCounter += 1
  return `item-${Date.now()}-${_itemKeyCounter}`
}

function serializeItemForApi(item) {
  const quantity = item.quantity || 0
  const unitPrice = item.unitPrice || 0
  return {
    id: item.id,
    itemType: item.itemType,
    itemId: item.itemId,
    itemName: item.itemName,
    itemDescription: item.itemDescription,
    quantity,
    unitPrice,
    unit: item.unit,
    taxRate: item.taxRate ?? 19,
    totalPrice: quantity * unitPrice,
    parentItemId: item.parentItemId || null,
    children: Array.isArray(item.children) ? item.children.map(serializeItemForApi) : []
  }
}

function sumItemsDeep(items) {
  if (!Array.isArray(items) || items.length === 0) return 0
  let total = 0
  for (const item of items) {
    total += (item.totalPrice || 0)
    if (Array.isArray(item.children) && item.children.length) {
      total += sumItemsDeep(item.children)
    }
  }
  return total
}

function countItemsDeep(items) {
  if (!Array.isArray(items) || items.length === 0) return 0
  let count = 0
  for (const item of items) {
    count += 1
    if (Array.isArray(item.children) && item.children.length) {
      count += countItemsDeep(item.children)
    }
  }
  return count
}

function onCustomerCreated(newCustomer) {
  selectedCustomer.value = newCustomer
  form.value.customerId = newCustomer.id
}

async function createArticleInline() {
  try {
    const response = await articleAPI.createArticle(articleForm.value)
    const newArticle = response.data
    emit('reload-articles')
    showCreateArticle.value = false
    articleForm.value = { name: '', description: '', unit: 'Stk', purchasePrice: 0, salesPrice: 0, equipmentId: null }
    itemTypeTab.value = 'articles'
    selectedArticleId.value = newArticle.id
    onArticleSelect()
    addSelectedArticle()
  } catch (err) {
    showToast(t('docForm.articleFailed', { reason: err.message }), { kind: 'error' })
  }
}

async function createServiceInline() {
  try {
    const response = await articleAPI.createService(serviceForm.value)
    const newService = response.data
    emit('reload-services')
    showCreateService.value = false
    serviceForm.value = { name: '', description: '', hourlyRate: 0, equipmentId: null }
    itemTypeTab.value = 'services'
    selectedServiceId.value = newService.id
    onServiceSelect()
    addSelectedService()
  } catch (err) {
    showToast(t('docForm.serviceFailed', { reason: err.message }), { kind: 'error' })
  }
}

function cancel() {
  emit('update:visible', false)
}

async function submit() {
  try {
    if (!form.value.customerId) {
      showToast(t('docForm.chooseCustomer'), { kind: 'error' })
      return
    }

    // Guard D: safety net for every other path that could silently clear
    // the per-document override (a stale modal reset, a dropdown
    // deselect, the "Standardvorlage" radio if Guard A was somehow
    // bypassed, etc.). If the form has no override but the document on
    // the server does, the next save would wipe the customisation.
    if (
      form.value.templateId == null
      && props.invoice?.templateId != null
      && isEditMode.value
      && !props.convertFromOffer
      && !props.convertFromCostCalc
    ) {
      if (!await askConfirm(t('docForm.confirmLoseOwn'))) {
        return
      }
    }

    if (!isCancelled(form.value.documentStatusId) && !isCancelled(props.invoice?.documentStatusId)
        && isCancelled(form.value.documentStatusId)) {
      if (!await askConfirm(t('docForm.confirmCancel'))) {
        form.value.documentStatusId = props.invoice?.documentStatusId || DRAFT
        return
      }
    }

    const isNonDraftEdit = isEditMode.value && props.invoice && !isDraft(props.invoice.documentStatusId)

    const originalItemCount = countItemsDeep(props.invoice?.items)
    const currentItemCount = countItemsDeep(form.value.items)
    const contentChanged = currentItemCount !== originalItemCount ||
        form.value.customerId !== props.invoice?.customerId

    const itemsWithTotals = form.value.items.map(serializeItemForApi)

    const grossAmount = sumItemsDeep(itemsWithTotals)

    // Issued invoices are frozen; the list only offers "Bearbeiten" for drafts.
    if (isNonDraftEdit && isBookkeepingRecord(props.invoice.documentTypeId)) {
      showToast(t('docForm.issuedFrozen'), { kind: 'error' })
      return
    }

    const submitData = {
      customerId: parseInt(form.value.customerId) || null,
      invoiceNumber: props.invoice?.invoiceNumber || '',
      invoiceDate: form.value.invoiceDate || null,
      dueDate: form.value.dueDate || null,
      workStartDate: form.value.workStartDate || null,
      workEndDate: form.value.workEndDate || null,
      notes: form.value.notes || '',
      documentStatusId: parseInt(form.value.documentStatusId) || DRAFT,
      items: itemsWithTotals,
      grossAmount: grossAmount,
      taxRate: isKleinunternehmer.value ? 0.0 : 19.0,
      taxTreatment: effectiveTreatment.value,
      taxExemptionReason: form.value.taxTreatment === 'TAX_EXEMPT' ? form.value.taxExemptionReason : '',
      // Paid dates follow from recorded payments (DocumentViewModal), never from the editor.
      paidDate: null,
      documentTypeId: targetTypeId.value || form.value.documentTypeId || props.documentType,
      templateId: form.value.templateId
    }

    if (isEditMode.value && props.invoice && !props.convertFromOffer && !props.convertFromCostCalc) {
      if (isNonDraftEdit && contentChanged) {
        const originalNumber = props.invoice?.invoiceNumber || ''
        const baseNumber = originalNumber.includes('/')
            ? originalNumber.substring(0, originalNumber.lastIndexOf('/'))
            : originalNumber

        submitData.invoiceNumber = baseNumber + '/'

        submitData.documentStatusId = DRAFT

        await invoiceAPI.updateInvoice(props.invoice.id, { documentStatusId: CANCELLED })
        const response = await invoiceAPI.createInvoice(submitData)
        emit('created', response.data)
      } else {
        const response = await invoiceAPI.updateInvoice(props.invoice.id, submitData)
        emit('updated', response.data)
      }
    } else {
      const response = await invoiceAPI.createInvoice(submitData)
      if ((props.convertFromOffer || props.convertFromCostCalc) && props.invoice) {
        try {
          await invoiceAPI.updateInvoiceStatus(props.invoice.id, CONVERTED, {
            convertedToInvoiceId: response.data.id
          })
        } catch (e) {
          console.warn('Failed to update source document status:', e)
        }
      }
      emit('created', response.data)
    }
    cancel()
  } catch (error) {
    console.error('Failed to save document:', error)
    showToast(t('common.saveFailed', { reason: error.message }), { kind: 'error' })
  }
}

</script>

<style scoped>
.modal-panel.wide {
  width: min(800px, calc(100vw - 40px));
  max-width: 800px;
  min-width: 0;
  height: min(90vh, 900px);
  height: min(90dvh, 900px);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.modal-form {
  display: flex;
  flex-direction: column;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  min-height: 0;
  flex: 1;
  overflow: hidden;
}

.scroll-container {
  width: 100%;
  max-width: 100%;
  min-width: 0;
  box-sizing: border-box;
  overflow-y: auto;
  overflow-x: hidden;
  overscroll-behavior-y: contain;
  scrollbar-gutter: stable;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 15px;
}

.modal-panel h2 {
  margin-top: 0;
  color: var(--color-text-strong);
  flex-shrink: 0;
}

.form-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  width: 100%;
  min-width: 0;
  align-items: start;
  gap: 12px;
}

.form-row .form-group {
  min-width: 0;
}

.form-row > .form-group:only-child {
  grid-column: 1 / -1;
}

.scroll-container > .form-group,
.scroll-container .form-row .form-group {
  margin-bottom: 0;
}

.form-group {
  min-width: 0;
  margin-bottom: 15px;
}

.form-group label {
  display: block;
  margin-bottom: 5px;
  font-weight: 600;
  color: var(--color-text-strong);
}

.form-group input,
.form-group select,
.form-group textarea {
  width: 100%;
  padding: 10px;
  border: 1px solid var(--color-border-strong);
  border-radius: 6px;
  font-size: 14px;
  box-sizing: border-box;
}

.tax-info {
  display: inline-block;
  padding: 8px 0;
  color: var(--color-text-muted);
}

.totals-summary {
  margin: 16px 0 8px auto;
  max-width: 340px;
  font-size: 0.95em;
}

.total-line {
  display: flex;
  justify-content: space-between;
  padding: 4px 0;
}

.total-line.gross {
  border-top: 2px solid var(--color-text-strong);
  margin-top: 4px;
  padding-top: 8px;
  font-weight: 700;
}

.tax-note {
  margin: 8px 0 0;
  font-size: 0.85em;
  color: var(--color-text-muted);
}

.required-hint {
  font-weight: normal;
  font-size: 0.85em;
  color: var(--color-text-muted);
}

.form-group input[readonly] {
  background-color: var(--color-surface-muted);
  color: var(--color-text-muted);
  cursor: default;
}

.invoice-number-preview {
  font-weight: 600;
  color: var(--color-text-strong);
}

.form-group textarea {
  min-height: 60px;
  resize: vertical;
}

.form-actions {
  margin-top: 20px;
  display: flex;
  gap: 10px;
}

.modal-panel.wide > .modal-form > .form-actions {
  flex: 0 0 auto;
  margin-top: 0;
  padding-top: 14px;
  border-top: 1px solid var(--color-border);
}

.modal-panel.wide > .modal-form > .form-actions button {
  flex: 1;
  min-height: 44px;
}

.customer-group {
  min-width: 0;
}

.customer-select-row {
  display: flex;
  gap: 8px;
}

.customer-select-row select,
.customer-select-row .customer-picker {
  flex: 1;
}

.customer-select-row button {
  flex-shrink: 0;
}

.date-with-toggle {
  display: flex;
  align-items: center;
  gap: 8px;
}

.date-with-toggle input {
  flex: 1;
  min-width: 0;
}

.date-with-toggle button {
  flex-shrink: 0;
}

.items-section {
  background: var(--color-surface-subtle);
  padding: 15px;
  border-radius: 8px;
  margin: 20px 0;
}

.items-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 15px;
  flex-wrap: wrap;
  gap: 10px;
}

.items-header h3 {
  margin: 0;
}

.items-hint {
  flex-basis: 100%;
  margin: 0;
  font-size: 0.85em;
  color: var(--color-text-muted);
}

.item-type-tabs {
  display: flex;
  gap: 5px;
}

.tab {
  padding: 8px 16px;
  border: none;
  background: var(--color-border);
  cursor: pointer;
  border-radius: 4px;
  font-size: 0.9em;
}

.tab.active {
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.item-selector {
  margin-bottom: 15px;
}

.selector-row {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}

.selector-row select {
  flex: 1;
  padding: 8px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
}

.selector-row button {
  flex-shrink: 0;
}

.selected-item-preview {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: var(--color-surface);
  padding: 10px;
  border-radius: 4px;
  border: 1px solid var(--color-border-strong);
}

.selected-item-preview span {
  color: var(--color-text-muted);
  font-size: 0.9em;
}

.item-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  align-items: center;
  background: var(--color-surface);
  padding: 8px;
  border-radius: 4px;
  border: 1px solid var(--color-border-strong);
  flex-wrap: nowrap;
}

.item-row input {
  flex: 1;
  min-width: 0;
  padding: 6px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  font-size: 13px;
}

.layout-section {
  background: var(--color-surface-subtle);
  border: 1px solid var(--color-border);
  border-radius: 8px;
  padding: 0;
  margin: 0;
}

.layout-details summary {
  cursor: pointer;
  padding: 12px 16px;
  font-weight: 600;
  color: var(--color-text-strong);
  user-select: none;
  list-style: none;
}

.layout-details summary::-webkit-details-marker {
  display: none;
}

.layout-details summary::before {
  content: '▶';
  display: inline-block;
  margin-right: 8px;
  font-size: 0.7em;
  transition: transform 0.15s;
}

.layout-details[open] summary::before {
  transform: rotate(90deg);
}

.layout-body {
  padding: 4px 16px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.layout-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.layout-row label {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
  font-weight: 400;
  color: var(--color-text-strong);
  cursor: pointer;
}

.layout-row select {
  flex: 1;
  min-width: 200px;
  padding: 6px 10px;
  border: 1px solid var(--color-border-strong);
  border-radius: 4px;
  font-size: 13px;
}

.layout-row select:disabled {
  background: var(--color-surface-muted);
  color: var(--color-text-subtle);
  cursor: not-allowed;
}

.layout-hint {
  color: var(--color-text-muted);
  font-size: 12px;
}

.template-editor-modal {
  align-items: stretch;
  padding: 0;
}

.template-editor-container {
  width: 100%;
  max-width: 1600px;
  height: 94vh;
  margin: 3vh auto;
  background: var(--color-surface);
  border-radius: 8px;
  overflow: hidden;
}

@media (max-width: 800px) {
  .form-group input,
  .form-group select,
  .form-group textarea { font-size: 16px; }
}

@media (max-width: 600px) {
  .modal-backdrop { align-items: stretch; padding: 0; }
  .modal-panel { width: 100%; max-width: none; height: 100vh; height: 100dvh; max-height: 100dvh; padding: 16px; border-radius: 0; }
  .document-modal { align-items: center; padding: 8px; box-sizing: border-box; }
  .document-modal > .modal-panel.wide {
    width: min(560px, calc(100vw - 24px));
    max-width: calc(100vw - 24px);
    height: min(92vh, 900px);
    height: min(92dvh, 900px);
    max-height: calc(100dvh - 16px);
    padding: 16px;
    border-radius: 14px;
  }
  .modal-panel.wide { padding: 16px; }
  .form-row { grid-template-columns: minmax(0, 1fr); gap: 12px; }
  .form-row > .form-group:only-child { grid-column: auto; }
  .modal-panel.wide,
  .modal-form,
  .scroll-container,
  .form-row,
  .form-group,
  .items-section,
  .items-tree { min-width: 0; max-width: 100%; }
  .form-group input,
  .form-group select,
  .form-group textarea { min-width: 0; max-width: 100%; }
  .customer-select-row { flex-wrap: nowrap; align-items: stretch; }
  .customer-select-row select { min-width: 0; }
  .customer-select-row button { width: 44px; min-height: 44px; }
  .items-section { padding: 10px; margin: 12px 0; }
  .item-type-tabs { flex-wrap: wrap; }
  .items-tree { min-width: 0; }
  .selector-row { flex-wrap: nowrap; align-items: stretch; }
  .selector-row select { width: auto; min-width: 0; }
  .selector-row button { width: 44px; min-height: 44px; }
  .selected-item-preview { align-items: stretch; flex-direction: column; gap: 8px; }
  .selected-item-preview span { min-width: 0; overflow-wrap: anywhere; }
  .form-actions { flex-wrap: nowrap; gap: 8px; }
  .form-actions button { flex: 1 1 0; min-height: 44px; padding-inline: 8px; }
  .layout-body { padding: 4px 12px 12px; }
  .layout-row { align-items: stretch; flex-direction: column; }
  .layout-row select { width: 100%; min-width: 0; }
  .layout-row > button { width: 100%; min-height: 44px; }
  .template-editor-container { height: 100dvh; margin: 0; border-radius: 0; }
}
</style>
