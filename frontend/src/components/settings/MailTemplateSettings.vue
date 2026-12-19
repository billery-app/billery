<template>
  <h3 id="mail-templates" tabindex="-1" class="mail-heading">{{ $t('mail.templates') }}</h3>
  <p class="muted">{{ $t('mail.templatesHint') }}</p>
  <div class="kinds" role="tablist" :aria-label="$t('mail.kind')">
    <button
      v-for="kind in KINDS"
      :key="kind"
      type="button"
      role="tab"
      :aria-selected="kind === activeKind ? 'true' : 'false'"
      :class="['btn', 'btn-small', kind === activeKind ? 'btn-primary' : 'btn-secondary']"
      @click="activeKind = kind"
    >
      {{ $t(`mail.kinds.${kind}`) }}
    </button>
  </div>
  <form v-if="current" class="template-form" data-testid="mail-template-form" @submit.prevent="$emit('save')">
    <!-- chips instead of {{braces}}, like the template editor; the stored text keeps {{name}} -->
    <div class="form-group">
      <span class="field-label" aria-hidden="true">{{ $t('mail.subject') }}</span>
      <VariableTextInput
        id="mail-template-subject"
        :key="`subject-${activeKind}`"
        :model-value="current.subject"
        :label="$t('mail.subject')"
        @update:model-value="emit('update', activeKind, 'subject', $event)"
      />
    </div>
    <div class="form-group">
      <span class="field-label" aria-hidden="true">{{ $t('mail.text') }}</span>
      <VariableTextInput
        id="mail-template-text"
        :key="`text-${activeKind}`"
        :model-value="current.text"
        :label="$t('mail.text')"
        multiline
        @update:model-value="emit('update', activeKind, 'text', $event)"
      />
    </div>
    <div class="form-actions">
      <button type="submit" class="btn btn-primary" :disabled="busy">{{ $t('mail.saveTemplates') }}</button>
    </div>
  </form>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import VariableTextInput from '../editor/VariableTextInput.vue'

/** The kinds of document with a mail template of their own, in display order (names: `mail.kinds`). */
const KINDS = ['invoice', 'credit_note', 'offer', 'cost_calculation', 'reminder', 'dunning_1', 'dunning_2'] as const

const props = defineProps<{
  templates: Record<string, { subject: string; text: string }>
  busy: boolean
}>()

const emit = defineEmits<{
  update: [kind: string, field: 'subject' | 'text', value: string]
  save: []
}>()

const activeKind = ref<string>('invoice')
const current = computed(() => props.templates[activeKind.value])
</script>

<style scoped>
.mail-heading { margin: var(--space-2) 0 0; font-size: 1rem; color: var(--color-text); }
.mail-heading:first-of-type { margin-top: 0; }
.muted { color: var(--color-text-muted); font-size: 0.92em; margin: 0; }
.template-form {
  border-top: 1px solid var(--color-border);
  padding-top: var(--space-3);
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}
.form-group { display: flex; flex-direction: column; gap: var(--space-1); margin: 0; }
.form-group .field-label { font-weight: var(--font-weight-medium); color: var(--color-text); }
.form-actions { display: flex; gap: var(--space-2); flex-wrap: wrap; }
.kinds { display: flex; flex-wrap: wrap; gap: var(--space-1); }
@media (max-width: 760px) {
  .form-actions .btn { width: 100%; }
}
</style>
