<template>
  <div v-if="visible" class="modal-backdrop" @click.self="cancel">
    <div class="modal-panel modal-panel-sm">
      <h2>{{ title }}</h2>
      <div class="form-group">
        <label>{{ $t('convert.invoiceDate') }}</label>
        <input v-model="form.invoiceDate" type="date" class="date-input" />
      </div>
      <div class="form-group">
        <label>{{ targetType === 2 ? $t('docForm.validUntil') : $t('convert.dueDate') }}</label>
        <input v-model="form.dueDate" type="date" class="date-input" />
      </div>
      <div v-if="validationError" class="error-msg">{{ validationError }}</div>
      <div class="form-actions">
        <button class="btn btn-primary" data-tour="convert-confirm" @click="confirm">{{ $t('convert.convert') }}</button>
        <button class="btn btn-secondary" @click="cancel">{{ $t('common.cancel') }}</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { useI18n } from 'vue-i18n'
import { ref, watch, computed } from 'vue'
import { localToday } from '../../utils/dates.ts'

const { t } = useI18n()

const props = defineProps({
  visible: Boolean,
  source: { type: Object, default: null },
  targetType: { type: Number, default: 1 }
})

const emit = defineEmits(['update:visible', 'convert'])

const title = computed(() => {
  if (props.targetType === 1) return t('convert.offerToInvoice')
  if (props.targetType === 2) return t('convert.calculationToOffer')
  return t('convert.convert')
})

const form = ref({
  invoiceDate: localToday(),
  dueDate: ''
})

const validationError = ref('')

watch(() => props.visible, (val) => {
  if (val && props.source) {
    form.value = {
      // the local day: toISOString() would give yesterday's date after midnight east of UTC
      invoiceDate: localToday(),
      dueDate: props.source.dueDate || ''
    }
    validationError.value = ''
  }
})

function confirm() {
  if (form.value.dueDate && form.value.invoiceDate && form.value.dueDate < form.value.invoiceDate) {
    validationError.value = t('convert.dueBeforeInvoice')
    return
  }
  validationError.value = ''
  emit('convert', {
    invoiceDate: form.value.invoiceDate,
    dueDate: form.value.dueDate
  })
  emit('update:visible', false)
}

function cancel() {
  emit('update:visible', false)
}
</script>

<style scoped>
h2 {
  margin-bottom: 20px;
}

.modal-panel .form-actions {
  justify-content: flex-end;
}

.error-msg {
  color: var(--color-danger);
  font-size: 13px;
  margin-bottom: 10px;
  padding: 8px 12px;
  background: var(--color-danger-soft);
  border-radius: 4px;
}
</style>
