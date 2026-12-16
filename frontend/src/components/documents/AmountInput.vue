<template>
  <input
    ref="field"
    :value="text"
    type="text"
    inputmode="decimal"
    autocomplete="off"
    :placeholder="placeholder"
    :title="error || $t('items.amount.hint')"
    :aria-invalid="error ? 'true' : undefined"
    :class="['row-input', 'row-input-num', { 'amount-invalid': error }]"
    @focus="focused = true"
    @input="onInput"
    @keydown.enter.prevent="commit"
    @blur="onBlur"
  />
</template>

<script setup lang="ts">
/**
 * A quantity or price field that also calculates: "3,5 × 4,2" becomes 14,7 on Enter or when the
 * field is left (`amountExpression.ts`). A plain number counts while it is typed, so the line total
 * follows; a text that is no amount marks the field invalid (browser validation, so the form is not
 * saved) and keeps the last value until it is corrected.
 */
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { evaluateAmount, formatAmount } from '../../utils/documents/amountExpression.ts'

const props = defineProps<{
  /** The stored value. */
  modelValue: number | string | null | undefined
  /** Places the field keeps: 4 for a quantity, 2 for a price. */
  scale: number
  /** Placeholder text. */
  placeholder?: string
}>()

const emit = defineEmits<{ 'update:modelValue': [value: number] }>()

const { t } = useI18n()
const field = ref<HTMLInputElement | null>(null)
const text = ref(formatAmount(props.modelValue))
const error = ref('')
const focused = ref(false)

// a value set from outside (a catalog item, a reset) shows while the field is not being edited
watch(() => props.modelValue, value => {
  if (!focused.value) text.value = formatAmount(value)
})

function setError(message: string) {
  error.value = message
  field.value?.setCustomValidity(message)
}

function onInput(event: Event) {
  text.value = (event.target as HTMLInputElement).value
  const result = evaluateAmount(text.value, props.scale)
  // a plain number counts at once; a calculation waits for Enter or leaving the field
  if (result.ok && !result.calculated) {
    setError('')
    emit('update:modelValue', result.value)
  }
}

/** Evaluates the text: a calculation becomes its result, a mistake marks the field. */
function commit() {
  const result = evaluateAmount(text.value, props.scale)
  if ('error' in result) {
    setError(t(`items.amount.${result.error}`, { places: props.scale }))
    return
  }
  setError('')
  text.value = formatAmount(result.value)
  emit('update:modelValue', result.value)
}

function onBlur() {
  focused.value = false
  commit()
}

defineExpose({ commit })
</script>

<style scoped>
.amount-invalid {
  border-color: var(--color-danger);
}
</style>
