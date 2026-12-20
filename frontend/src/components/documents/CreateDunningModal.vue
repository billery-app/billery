<template>
  <div v-if="visible" class="modal-backdrop dunning-backdrop" @click.self="close">
    <div class="modal-panel modal-panel-lg" role="dialog" aria-labelledby="create-dunning-title" data-testid="create-dunning">
      <h2 id="create-dunning-title">{{ $t('dunning.create.title', { number: invoiceNumber }) }}</h2>
      <p v-if="loading" class="muted">{{ $t('common.loading') }}</p>
      <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
      <form v-if="!loading && stages.length" class="dunning-form" @submit.prevent="create">
        <div class="form-row">
          <div class="form-group">
            <label for="dunning-stage">{{ $t('dunning.create.stage') }}</label>
            <select id="dunning-stage" v-model.number="form.stage" class="form-control" data-testid="dunning-stage" @change="applyDefaults">
              <option v-for="stage in stages" :key="stage" :value="stage">{{ $t(`dunning.stages.${stage}`) }}</option>
            </select>
          </div>
          <div class="form-group">
            <label for="dunning-fee">{{ $t('dunning.fee') }}</label>
            <input id="dunning-fee" v-model.number="form.fee" class="form-control" type="number" min="0" step="0.01" data-testid="dunning-fee" />
          </div>
          <div class="form-group">
            <label for="dunning-due">{{ $t('dunning.dueDate') }}</label>
            <input id="dunning-due" v-model="form.dueDate" class="form-control" type="date" :min="tomorrow" required data-testid="dunning-due" />
          </div>
        </div>
        <div class="form-group">
          <span class="field-label" aria-hidden="true">{{ $t('dunning.text') }}</span>
          <VariableTextInput id="dunning-text" v-model="form.text" :label="$t('dunning.text')" multiline data-testid="dunning-text" />
        </div>
        <p class="notice notice-warning">{{ $t('dunning.create.frozen') }}</p>
        <div class="form-actions">
          <button type="submit" class="btn btn-primary" :disabled="busy" data-testid="dunning-create">
            {{ $t('dunning.create.submit') }}
          </button>
          <button type="button" class="btn btn-secondary" :disabled="busy" @click="close">{{ $t('common.cancel') }}</button>
        </div>
      </form>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import dunningService from '../../services/api/dunningService.ts'
import VariableTextInput from '../editor/VariableTextInput.vue'
import { localToday } from '../../utils/dates.ts'
import { LAST_DUNNING_STAGE } from '../../utils/documents/documentStatus.ts'

const { t } = useI18n()

/**
 * Creates a payment reminder or dunning letter for an overdue invoice (#70): stage, fee, new
 * deadline and letter text, prefilled from Einstellungen → Dokumentvorlagen → Mahnungen and refilled when the stage
 * changes. The dunning is issued and frozen when it is created (GoBD); sending it is a separate
 * step (`created` hands it to the parent, which opens the mail dialog).
 */
const props = defineProps({
  visible: Boolean,
  invoiceId: { type: Number, required: true },
  invoiceNumber: { type: String, default: '' },
  /** The highest stage the invoice already has, or null: only higher stages are offered. */
  highestStage: { type: Number, default: null },
  /** The service (tests replace it). */
  api: { type: Object, default: () => dunningService }
})

const emit = defineEmits(['update:visible', 'created'])

/** @type {import('vue').Ref<import('@/api/types.js').DunningStageSettings[]>} */
const defaults = ref([])
const form = ref({ stage: 0, fee: 0, dueDate: '', text: '' })
const loading = ref(false)
const busy = ref(false)
const error = ref(null)

/** The stages still possible, lowest first. */
const stages = computed(() => {
  const from = props.highestStage == null ? 0 : props.highestStage + 1
  const all = []
  for (let stage = from; stage <= LAST_DUNNING_STAGE; stage++) all.push(stage)
  return all
})

const tomorrow = computed(() => addDays(localToday(), 1))

/** `YYYY-MM-DD` plus days, in local time. */
function addDays(isoDay, days) {
  const [year, month, day] = isoDay.split('-').map(Number)
  return localToday(new Date(year, month - 1, day + days))
}

/** Fills fee, deadline and text from the defaults of the chosen stage. */
function applyDefaults() {
  const stage = defaults.value.find(s => s.stage === form.value.stage)
  if (!stage) return
  form.value = {
    ...form.value,
    fee: Number(stage.fee),
    dueDate: addDays(localToday(), stage.days),
    text: stage.text
  }
}

watch(
  () => props.visible,
  async visible => {
    if (!visible) return
    error.value = null
    loading.value = true
    try {
      defaults.value = await props.api.settings()
      form.value = { stage: stages.value[0] ?? 0, fee: 0, dueDate: '', text: '' }
      applyDefaults()
    } catch (err) {
      error.value = t('common.loadFailed', { reason: err.message })
    } finally {
      loading.value = false
    }
  },
  { immediate: true }
)

function close() {
  if (busy.value) return
  emit('update:visible', false)
}

async function create() {
  busy.value = true
  error.value = null
  try {
    const created = await props.api.create(props.invoiceId, {
      stage: form.value.stage,
      fee: Number(form.value.fee) || 0,
      dueDate: form.value.dueDate,
      text: form.value.text
    })
    emit('created', created)
    emit('update:visible', false)
  } catch (err) {
    error.value = err.message
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.dunning-backdrop { z-index: var(--z-modal-nested); }
h2 { margin-bottom: var(--space-4); }
.dunning-form { display: flex; flex-direction: column; gap: var(--space-2); }
.form-row { display: grid; grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr)); gap: var(--space-2); }
.form-group { display: flex; flex-direction: column; gap: var(--space-1); margin: 0; }
.form-group label, .form-group .field-label { font-weight: var(--font-weight-medium); color: var(--color-text); }
.form-actions { display: flex; gap: var(--space-2); flex-wrap: wrap; margin-top: var(--space-2); }
.muted { color: var(--color-text-muted); margin: 0; }
.notice { margin: 0; padding: var(--space-2) var(--space-3); border-radius: var(--radius-md); }
.notice-error { background: var(--color-danger-soft); color: var(--color-danger-hover); }
.notice-warning { background: var(--color-warning-soft); color: var(--color-warning-text); }
</style>
