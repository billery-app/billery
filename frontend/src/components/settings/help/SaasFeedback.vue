<template>
  <component
    :is="badge ? FeedbackBadge : 'form'"
    v-if="maxLength"
    v-bind="badge ? { prefix: 'saas-feedback', title: t('saasFeedback.title') } : { class: 'card help-card', 'data-testid': 'saas-feedback' }"
    @submit.prevent="submit"
  >
    <h3 v-if="!badge">{{ t('saasFeedback.title') }}</h3>
    <p class="muted">
      {{ t('saasFeedback.note') }}
      <a v-if="session.legal.privacyUrl" :href="session.legal.privacyUrl" target="_blank" rel="noopener noreferrer">{{ t('legal.privacy') }}</a>
    </p>
    <label>
      {{ t('feedback.category') }}
      <select v-model="category" class="form-control" :disabled="busy">
        <option value="">{{ t('saasFeedback.none') }}</option>
        <option v-for="item in ['idea', 'problem', 'question']" :key="item" :value="item">
          {{ t(`feedback.categories.${item}`) }}
        </option>
      </select>
    </label>
    <label>
      {{ t('feedback.message') }}
      <textarea v-model="message" rows="4" class="form-control" :maxlength="maxLength" :disabled="busy" required></textarea>
      <span class="muted">{{ formatNumber(message.length) }} / {{ formatNumber(maxLength) }}</span>
    </label>
    <label class="reply">
      <input v-model="reply" type="checkbox" :disabled="busy" />
      {{ t('saasFeedback.reply') }}
    </label>
    <p v-if="error" class="notice notice-error" role="alert">{{ error }}</p>
    <div>
      <button type="submit" class="btn btn-primary" :disabled="busy || !message.trim()">
        {{ busy ? t('feedback.sending') : t('feedback.send') }}
      </button>
    </div>
  </component>
</template>

<script setup lang="ts">
import FeedbackBadge from '../../shell/FeedbackBadge.vue'
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { isAxiosError } from 'axios'
import { showToast } from '../../../composables/useToast.ts'
import feedback, { type FeedbackInput } from '../../../services/api/saasFeedbackService.ts'
import { session } from '../../../services/platform/session.js'
import { errorText } from '../../../services/platform/apiErrors.ts'
import { formatNumber } from '../../../utils/format.ts'

/** The shell supplies the dialog heading. Help uses a standalone card. */
defineProps<{ badge?: boolean }>()
const { t } = useI18n()
const maxLength = ref(0)
const message = ref('')
const category = ref<FeedbackInput['category']>('')
const reply = ref(false)
const busy = ref(false)
const error = ref('')

/** Both entry points mount this form only in SaaS. The server also checks the active company's status. */
onMounted(async () => {
  try {
    const state = await feedback.state()
    if (state.enabled === true) maxLength.value = state.maxLength
  } catch {
    // An unavailable optional channel must not block the rest of Help.
  }
})

/** Keep the draft on failure. Consent applies to one successfully delivered message only. */
async function submit(): Promise<void> {
  if (busy.value || !message.value.trim()) return
  busy.value = true
  error.value = ''
  try {
    await feedback.send({ message: message.value.trim(), category: category.value, reply: reply.value })
    message.value = ''
    category.value = ''
    reply.value = false
    showToast(t('feedback.thanks'), { kind: 'success' })
  } catch (cause) {
    const data: unknown = isAxiosError(cause) ? cause.response?.data : undefined
    error.value = errorText(data) ?? t('feedback.failed')
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
.help-card { display: flex; flex-direction: column; gap: var(--space-4); }
h3 { margin: 0; font-size: 1rem; color: var(--color-text); }
.muted { margin: 0; color: var(--color-text-muted); }
.form-control { display: block; margin-top: var(--space-2); }
textarea { resize: vertical; }
.reply { display: flex; align-items: baseline; gap: var(--space-2); }
</style>
