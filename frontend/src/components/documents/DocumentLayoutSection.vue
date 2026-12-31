<template>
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
              :checked="templateId === null"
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
              :checked="templateId !== null"
              @change="onLayoutModePick"
            />
            {{ $t('docForm.savedTemplate') }}
          </label>
          <select v-model="templateId" :disabled="templateId === null">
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
            :title="canCustomize ? $t('docForm.customizeTooltip') : $t('docForm.saveFirst')"
            @click="openCustomize"
          >
            {{ $t('docForm.customize') }}
          </button>
          <small v-if="!canCustomize" class="layout-hint">{{ $t('docForm.saveFirstHint') }}</small>
          <small v-else-if="templateId" class="layout-hint">
            {{ $t('docForm.currentOwn', { id: templateId }) }}
          </small>
        </div>
      </div>
    </details>

    <div v-if="showTemplateEditor" class="modal-backdrop template-editor-modal" @click.self="onBackdropClick">
      <div class="template-editor-container">
        <TemplateEditor
          ref="editorRef"
          :template="editingTemplate"
          :live-data="editingLiveData"
          @save="onCustomTemplateSaved"
          @cancel="closeTemplateEditor"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { components } from '../../api/schema'
import TemplateEditor from '../editor/TemplateEditor.vue'
import { showToast } from '../../composables/useToast.ts'
import { askConfirm } from '../../composables/useConfirm.ts'
import invoiceAPI from '../../services/api/invoiceService.js'
import customerAPI from '../../services/api/customerService.js'
import templateAPI from '../../services/api/templateService.js'
import { buildPreviewVariables, buildLineItemsData } from '../../utils/template/invoiceVariables.ts'
import type { LiveData } from '../../utils/template/previewData.ts'
import type { PreviewTotals } from '../../utils/template/blockRegistry.ts'

/**
 * The "Layout" section of the document form (out of `DocumentModal`, #84): which template the PDF
 * of this one document uses. Either the type default (`templateId` null), a saved template of the
 * type, or the document's own copy, made with "Anpassen…" in the template editor.
 *
 * The own copy is only created when the editor saves (`POST /api/templates/from-document/{id}`
 * with the editor's draft): cancelling leaves the document and the database untouched. Editing an
 * existing copy saves into that copy (`PUT /api/templates/{id}`; the editor's form has no id of its
 * own). Choosing "Standardvorlage" for a document that has an own copy asks first.
 * Details: `docs/architecture/template-system.md`.
 */
type Template = components['schemas']['InvoiceTemplateDto']
type Invoice = components['schemas']['InvoiceDto']
type Customer = components['schemas']['Customer']
type Owner = components['schemas']['Owner']


const props = defineProps<{
  /** The document's type, whose templates are offered. */
  documentTypeId: number
  /** The document as stored, or null for a new one (which cannot have an own copy yet). */
  document: Invoice | null
  /** The chosen customer, if already loaded, for the editor's preview. */
  customer?: Customer | null
  /** The company master data, for draft Skonto preview. */
  owner?: Owner | null
}>()

/** The template of this document; null for the type default. */
const templateId = defineModel<number | null>({ required: true })

const { t } = useI18n()

const availableTemplates = ref<Template[]>([])
const showTemplateEditor = ref(false)
const editingTemplate = ref<Template | null>(null)
const editingLiveData = ref<LiveData | null>(null)
/**
 * True when "Anpassen…" opened the type default for a document without an own copy: saving creates
 * the copy. False when the document has one: saving writes into it.
 */
const editingIsNewOverride = ref(false)
const editorRef = ref<{ requestClose?: () => unknown } | null>(null)

/** Only a stored document has a row to attach an own copy to. */
const canCustomize = computed(() => props.document?.id != null)

/** The saved templates of the type, for the picker. */
async function loadTemplates(): Promise<void> {
  if (!props.documentTypeId) {
    availableTemplates.value = []
    return
  }
  try {
    const response = await templateAPI.getTemplatesByDocumentType(props.documentTypeId)
    availableTemplates.value = response.data || []
  } catch (e) {
    console.warn('Failed to load templates for picker:', e)
    availableTemplates.value = []
  }
}

watch(() => props.documentTypeId, loadTemplates, { immediate: true })

/**
 * "Standardvorlage": dropping an own copy would discard the user's customisation, so it asks
 * first; declined, the radio shows the copy again.
 */
async function onLayoutModeDefault(): Promise<void> {
  const own = props.document?.templateId
  if (own != null && !(await askConfirm(t('docForm.confirmRemoveOwn')))) {
    templateId.value = own
    return
  }
  templateId.value = null
}

/** "Gespeicherte Vorlage": preselects the first one, so the picker is not left on its placeholder. */
function onLayoutModePick(): void {
  const first = availableTemplates.value[0]
  if (templateId.value === null && first?.id != null) {
    templateId.value = first.id
  }
}

/**
 * Opens the editor. On the document's own copy, saving writes into it. On anything shared (the
 * type default, or a saved template chosen in the picker) the template is only the draft's start:
 * saving makes an own copy, so a change in "Anpassen…" never reaches other documents.
 */
async function openCustomize(): Promise<void> {
  if (!canCustomize.value || !props.document) {
    return
  }
  const chosen = templateId.value
  let template: Template
  try {
    const response = chosen
      ? await templateAPI.getTemplate(chosen)
      : await templateAPI.getDefaultTemplate(props.documentTypeId)
    template = response.data
  } catch (e) {
    console.error('Failed to load the template to customise:', e)
    const reason = e instanceof Error ? e.message : String(e)
    showToast(t(chosen ? 'docForm.ownLoadFailed' : 'docForm.defaultLoadFailed', { reason }), {
      kind: 'error'
    })
    return
  }
  editingTemplate.value = template
  editingIsNewOverride.value = template.documentSpecific !== true
  editingLiveData.value = await livePreviewData(props.document)
  showTemplateEditor.value = true
}

/** The document's customer, its values and its lines for the editor's preview. */
async function livePreviewData(invoice: Invoice): Promise<LiveData> {
  let customer: Customer | null =
    props.customer && Number(props.customer.id) === Number(invoice.customerId) ? props.customer : null
  if (!customer && invoice.customerId) {
    try {
      customer = (await customerAPI.getCustomer(invoice.customerId)).data
    } catch (e) {
      console.warn('Failed to load customer for live preview:', e)
    }
  }
  const { variables, totals } = buildPreviewVariables({ invoice, customer, owner: props.owner ?? null })
  // Keep the encoded account with the image so edits can invalidate it immediately.
  const transfer = invoice.id
    ? await invoiceAPI.getGiroCode(invoice.id).then(({ data }) => data).catch(() => undefined)
    : undefined
  return {
    giroCode: transfer?.iban ? transfer.image ?? undefined : undefined,
    giroIban: transfer?.iban,
    variables,
    totals: totals as unknown as PreviewTotals,
    items: buildLineItemsData(invoice.items),
    invoiceId: invoice.id ?? undefined
  }
}

function closeTemplateEditor(): void {
  showTemplateEditor.value = false
  editingTemplate.value = null
  editingLiveData.value = null
  editingIsNewOverride.value = false
}

/** A click beside the editor goes through its unsaved-changes question. */
function onBackdropClick(): void {
  if (typeof editorRef.value?.requestClose === 'function') {
    editorRef.value.requestClose()
  } else {
    closeTemplateEditor()
  }
}

/**
 * The editor saved: creates the own copy with the draft (one call, which also stores the
 * document's `template_id`), or writes the draft into the existing copy. Forgetting the second
 * call once dropped every edit silently (2026-06-20).
 */
async function onCustomTemplateSaved(saved: Template | null): Promise<void> {
  try {
    if (saved && editingIsNewOverride.value && props.document?.id != null) {
      const sourceId = editingTemplate.value?.id
      const response = await templateAPI.cloneForDocument(props.document.id, sourceId, saved)
      templateId.value = response.data.id ?? null
    } else if (saved && templateId.value != null) {
      await templateAPI.updateTemplate(templateId.value, saved)
    }
  } catch (e) {
    console.error('Failed to save custom template:', e)
    const reason = e instanceof Error ? e.message : String(e)
    showToast(t('docForm.ownSaveFailed', { reason }), { kind: 'error' })
  }
  closeTemplateEditor()
}

defineExpose({ onLayoutModeDefault, onLayoutModePick, openCustomize, onCustomTemplateSaved, closeTemplateEditor })
</script>

<style scoped>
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

@media (max-width: 600px) {
  .layout-body { padding: 4px 12px 12px; }
  .layout-row { align-items: stretch; flex-direction: column; }
  .layout-row select { width: 100%; min-width: 0; }
  .layout-row > button { width: 100%; min-height: 44px; }
  .template-editor-container { height: 100dvh; margin: 0; border-radius: 0; }
}
</style>
