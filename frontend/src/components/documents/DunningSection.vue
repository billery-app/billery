<template>
  <div v-if="dunnings.length || canCreate" class="dunning-section" data-testid="dunning-section">
    <div class="dunning-head">
      <h3>{{ $t('dunning.title') }}</h3>
      <button
        v-if="canCreate"
        type="button"
        class="btn btn-secondary"
        data-testid="dunning-open-create"
        @click="showCreate = true"
      >{{ $t('dunning.create.open') }}</button>
    </div>
    <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
    <ul v-if="dunnings.length" class="dunning-list" :aria-label="$t('dunning.title')">
      <li v-for="d in dunnings" :key="d.id" class="dunning-item" :data-testid="`dunning-row-${d.stage}`">
        <div class="dunning-main">
          <span class="dunning-stage">{{ $t(`dunning.stages.${d.stage}`) }}</span>
          <span class="dunning-meta">
            {{ $t('dunning.meta', { date: formatDate(d.dunningDate), due: formatDate(d.dueDate) }) }}
            ·
            <span :class="d.lastSentAt ? 'is-sent' : 'not-sent'">{{
              d.lastSentAt ? $t('dunning.sentAt', { when: formatDateTime(d.lastSentAt) }) : $t('dunning.notSent')
            }}</span>
          </span>
        </div>
        <div class="dunning-amount">
          <span class="dunning-total">{{ formatCurrency(d.totalAmount) }}</span>
          <span v-if="breakdown(d)" class="dunning-breakdown" :data-testid="`dunning-breakdown-${d.stage}`">{{ breakdown(d) }}</span>
        </div>
        <div class="dunning-actions">
          <button type="button" class="btn btn-secondary" @click="downloadPdf(d)">PDF</button>
          <button
            v-if="canSendMail"
            type="button"
            class="btn btn-secondary"
            :data-testid="`dunning-mail-${d.stage}`"
            @click="mailId = d.id"
          >{{ $t('view.mail') }}</button>
        </div>
      </li>
    </ul>
    <CreateDunningModal
      v-model:visible="showCreate"
      :invoice-id="invoice.id"
      :invoice-number="invoice.invoiceNumber || ''"
      :highest-stage="highestStage"
      :api="api"
      @created="onCreated"
    />
    <SendMailModal :visible="mailId !== null" :document-id="mailId" @update:visible="v => { if (!v) mailId = null }" @sent="reload" />
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import dunningService from '../../services/api/dunningService.ts'
import invoiceAPI from '../../services/api/invoiceService.js'
import { downloadBlob } from '../../utils/fileValidation.ts'
import { formatCurrency, formatDate, formatDateTime } from '../../utils/format.ts'
import { isInvoiceOverdue, LAST_DUNNING_STAGE } from '../../utils/documents/documentStatus.ts'
import { activeRole, isSaas, session } from '../../services/platform/session.js'
import CreateDunningModal from './CreateDunningModal.vue'
import SendMailModal from './SendMailModal.vue'

const { t } = useI18n()

/**
 * The payment reminders and dunning letters of an issued invoice (#70), in the document view: each
 * with its stage, date, deadline and amounts, whether it was sent, its PDF and "E-Mail". While the
 * invoice is overdue and the last stage is not reached, "Mahnung erstellen" opens the dialog; a new
 * dunning goes straight on to the mail dialog. Nothing is ever sent without the user's click.
 */
const props = defineProps({
  /** The invoice (`InvoiceDto`). */
  invoice: {
    type: /** @type {import('vue').PropType<import('@/api/types.js').InvoiceDto>} */ (Object),
    required: true
  },
  /** The service (tests replace it). */
  api: { type: Object, default: () => dunningService }
})

/** `changed`: a dunning was created or sent (the parent reloads history and list). */
const emit = defineEmits(['changed'])

/** @type {import('vue').Ref<import('@/api/types.js').DunningDto[]>} */
const dunnings = ref([])
const error = ref(null)
const showCreate = ref(false)
/** The dunning whose mail dialog is open, or null. */
const mailId = ref(null)

const readOnly = computed(() => isSaas() && activeRole() === 'READER')
const canSendMail = computed(() => !session.demo && !readOnly.value)
const highestStage = computed(() =>
  dunnings.value.length ? Math.max(...dunnings.value.map(d => d.stage)) : null
)
const canCreate = computed(() =>
  !readOnly.value
  && isInvoiceOverdue(props.invoice)
  && (highestStage.value === null || highestStage.value < LAST_DUNNING_STAGE)
)

async function load() {
  error.value = null
  try {
    dunnings.value = await props.api.list(props.invoice.id)
  } catch (err) {
    error.value = t('common.loadFailed', { reason: err.message })
  }
}

watch(() => props.invoice.id, load, { immediate: true })

async function reload() {
  await load()
  emit('changed')
}

/** A new dunning is listed, and its mail dialog opens (when the user may send mails). */
async function onCreated(created) {
  await reload()
  if (canSendMail.value) mailId.value = created.id
}

/**
 * How the amount asked for is made up: open amount, the earlier letters' fees, this fee. Empty
 * without any fee: then the amount is just the open amount.
 */
function breakdown(d) {
  if (!(Number(d.fee) > 0) && !(Number(d.previousFees) > 0)) return ''
  const amounts = { open: formatCurrency(d.openAmount), fee: formatCurrency(d.fee) }
  return Number(d.previousFees) > 0
    ? t('dunning.breakdownPrevious', { ...amounts, previous: formatCurrency(d.previousFees) })
    : t('dunning.breakdown', amounts)
}

/** The frozen letter, under the name the server gives it (stage, invoice number, date). */
async function downloadPdf(d) {
  error.value = null
  try {
    const response = await invoiceAPI.downloadInvoicePdf(d.id)
    const header = response.headers?.['content-disposition'] || ''
    const name = /filename="([^"]+)"/.exec(header)?.[1] || `${t(`dunning.stages.${d.stage}`)}_${props.invoice.invoiceNumber}.pdf`
    downloadBlob(new Blob([response.data], { type: 'application/pdf' }), name)
  } catch (err) {
    error.value = t('dunning.pdfFailed', { reason: err.message })
  }
}
</script>

<style scoped>
.dunning-section { margin-bottom: 24px; }
.dunning-head { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2); margin-bottom: 12px; }
.dunning-head h3 { margin: 0; color: var(--color-text-strong); font-size: 1.1em; }
/* Same size as the buttons of the dialog's action bar. */
.dunning-head .btn,
.dunning-actions .btn { padding: 8px var(--space-3); white-space: nowrap; }
.dunning-list { margin: 0; padding: 0; list-style: none; border-top: 1px solid var(--color-border); }
.dunning-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-4);
  padding: 12px 0;
  border-bottom: 1px solid var(--color-border);
}
.dunning-main { display: flex; flex: 1 1 220px; flex-direction: column; gap: 2px; min-width: 0; }
.dunning-stage { color: var(--color-text-strong); font-weight: var(--font-weight-semibold); }
.dunning-meta,
.dunning-breakdown { color: var(--color-text-muted); font-size: var(--font-size-sm); }
.not-sent { color: var(--color-warning-text, var(--color-text-muted)); }
.is-sent,
.not-sent { white-space: nowrap; }
/* The breakdown wraps inside its column, so the buttons stay on the row. */
.dunning-amount { display: flex; flex: 1 1 200px; flex-direction: column; align-items: flex-end; gap: 2px; min-width: 0; text-align: right; }
.dunning-total { color: var(--color-text-strong); font-weight: var(--font-weight-semibold); font-variant-numeric: tabular-nums; }
.dunning-breakdown { font-variant-numeric: tabular-nums; }
.dunning-actions { display: flex; flex: none; gap: var(--space-2); margin-left: auto; }
.notice { margin: 0 0 var(--space-2); padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); }
.notice-error { background: var(--color-danger-soft); color: var(--color-danger-hover); }
</style>
