<template>
  <div v-if="visible" class="modal-backdrop recurring-backdrop" @click.self="close">
    <div class="modal-panel recurring-plan" role="dialog" aria-labelledby="recurring-title" data-testid="recurring-plan">
      <h2 id="recurring-title">{{ $t('recurring.setUpTitle') }}</h2>
      <p class="muted">{{ $t('recurring.setUpHint') }}</p>
      <form class="recurring-form" @submit.prevent="save">
        <div class="form-group">
          <label for="recurring-interval">{{ $t('recurring.interval') }}</label>
          <select id="recurring-interval" v-model.number="intervalMonths" class="form-control" data-testid="recurring-interval">
            <option v-for="months in INTERVALS" :key="months" :value="months">{{ $t(`recurring.intervals.${months}`) }}</option>
          </select>
        </div>
        <div class="form-group">
          <label for="recurring-start">{{ $t('recurring.start') }}</label>
          <input id="recurring-start" v-model="startDate" type="date" class="form-control" required data-testid="recurring-start" />
        </div>
        <div class="form-group">
          <label for="recurring-end">{{ $t('recurring.endOptional') }}</label>
          <input id="recurring-end" v-model="endDate" type="date" class="form-control" :min="startDate" data-testid="recurring-end" />
        </div>
        <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
        <div class="modal-actions">
          <button type="submit" class="btn btn-primary" :disabled="saving || !startDate" data-testid="recurring-save">{{ $t('recurring.setUp') }}</button>
          <button type="button" class="btn btn-secondary" @click="close">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import recurringPlans, { INTERVALS } from '../../services/api/recurringPlanService.ts'
import { showToast } from '../../composables/useToast.ts'
import { localToday } from '../../utils/dates.ts'
import { formatDate } from '../../utils/format.ts'

/**
 * "Als Serie einrichten" in the document view (#71): repeats the shown invoice every month, quarter
 * or year, from a first date (preset: one month after the invoice, or today) to an optional end.
 * The server's background job then creates a draft on every date; the user issues each one.
 */
const props = withDefaults(
  defineProps<{
    visible: boolean
    /** The invoice to repeat. */
    invoiceId: number | null
    /** Its date (ISO), for the preset of the first date. */
    invoiceDate?: string | null
    api?: typeof recurringPlans
  }>(),
  { invoiceDate: null, api: () => recurringPlans }
)
const emit = defineEmits<{ 'update:visible': [value: boolean]; created: [] }>()

const { t } = useI18n()
const intervalMonths = ref<number>(1)
const startDate = ref('')
const endDate = ref('')
const saving = ref(false)
const error = ref('')

/** One interval after the invoice, or today when it has no date or that day has passed. */
function presetStart(): string {
  const today = localToday()
  if (!props.invoiceDate) return today
  const date = new Date(`${props.invoiceDate}T00:00:00`)
  date.setMonth(date.getMonth() + intervalMonths.value)
  const next = `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
  return next < today ? today : next
}

watch(
  () => props.visible,
  open => {
    if (!open) return
    intervalMonths.value = 1
    startDate.value = presetStart()
    endDate.value = ''
    error.value = ''
  },
  { immediate: true }
)

function close(): void {
  emit('update:visible', false)
}

async function save(): Promise<void> {
  if (props.invoiceId === null || !startDate.value) return
  saving.value = true
  error.value = ''
  try {
    const plan = await props.api.create({
      sourceInvoiceId: props.invoiceId,
      intervalMonths: intervalMonths.value,
      startDate: startDate.value,
      endDate: endDate.value || undefined
    })
    showToast(t('recurring.created', { date: formatDate(plan.nextDate) }), { kind: 'success' })
    emit('created')
    close()
  } catch (err) {
    error.value = (err as Error).message
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.recurring-plan {
  max-width: 460px;
}

.recurring-form .modal-actions {
  display: flex;
  gap: var(--space-2);
  justify-content: flex-end;
}
</style>
