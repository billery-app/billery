<template>
  <div v-if="enabled" class="feedback" :class="{ open }" data-testid="demo-feedback">
    <button
      ref="toggle"
      type="button"
      class="feedback-toggle"
      :aria-expanded="open ? 'true' : 'false'"
      aria-controls="demo-feedback-panel"
      :aria-label="$t('feedback.open')"
      :title="$t('feedback.open')"
      data-testid="demo-feedback-toggle"
      @click="open ? close() : show()"
    >
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 5h16v11H9l-5 4z" />
      </svg>
      <span class="feedback-toggle-label">{{ $t('feedback.label') }}</span>
    </button>

    <form
      v-show="open"
      id="demo-feedback-panel"
      class="feedback-panel"
      role="dialog"
      :aria-label="$t('feedback.title')"
      data-testid="demo-feedback-panel"
      @submit.prevent="submit"
      @keydown.esc="close"
    >
      <div class="feedback-head">
        <h2>{{ $t('feedback.title') }}</h2>
        <button type="button" class="feedback-close" :aria-label="$t('feedback.close')" @click="close">×</button>
      </div>

      <template v-if="sent">
        <p class="feedback-thanks" role="status" data-testid="demo-feedback-thanks">{{ $t('feedback.thanks') }}</p>
        <button type="button" class="btn btn-secondary btn-small" @click="reset">{{ $t('feedback.another') }}</button>
      </template>

      <template v-else>
        <div class="feedback-categories" role="radiogroup" :aria-label="$t('feedback.category')">
          <label v-for="option in CATEGORIES" :key="option" class="feedback-chip" :class="{ selected: category === option }">
            <input v-model="category" type="radio" name="feedback-category" :value="option" />
            {{ $t(`feedback.categories.${option}`) }}
          </label>
        </div>
        <label class="feedback-field">
          <span class="sr-only">{{ $t('feedback.message') }}</span>
          <textarea
            ref="message"
            v-model="message"
            rows="4"
            :maxlength="maxLength"
            :placeholder="$t('feedback.placeholder')"
            required
            data-testid="demo-feedback-message"
          ></textarea>
          <span class="feedback-count">{{ message.length }} / {{ maxLength }}</span>
        </label>
        <label class="feedback-field">
          <span class="feedback-label">{{ $t('feedback.email') }}</span>
          <input v-model="email" type="email" autocomplete="email" maxlength="200" data-testid="demo-feedback-email" />
        </label>
        <!-- people leave this empty; bots fill it (the server then drops the message) -->
        <input v-model="website" class="feedback-trap" type="text" name="website" tabindex="-1" autocomplete="off" aria-hidden="true" />
        <p class="feedback-note">{{ $t('feedback.note') }}</p>
        <p v-if="error" class="feedback-error" role="alert" data-testid="demo-feedback-error">{{ error }}</p>
        <button type="submit" class="btn btn-primary" :disabled="busy || !message.trim()" data-testid="demo-feedback-send">
          {{ busy ? $t('feedback.sending') : $t('feedback.send') }}
        </button>
      </template>
    </form>
  </div>
</template>

<script>
import feedbackService from '../../services/api/feedbackService.js'
import { session } from '../../services/platform/session.js'
import { errorText } from '../../services/platform/apiErrors.ts'

const CATEGORIES = ['idea', 'problem', 'question']

/**
 * Feedback from visitors of the public demo to its operator (#60): a small button that opens a
 * mini form. On a wide screen it floats at the bottom right; on a phone it sits in the header and
 * the form opens below it (the bottom navigation stays free). Hidden while the tour runs.
 *
 * Shown only in the demo when the server offers it (`GET /api/demo/feedback`, the demo with a
 * configured ntfy topic); in any other installation nothing is rendered and nothing is asked.
 * Closing keeps a started text; a sent message clears the form.
 */
export default {
  name: 'DemoFeedback',
  props: {
    /** The feedback service (tests replace it). */
    api: { type: Object, default: () => feedbackService }
  },
  data() {
    return {
      CATEGORIES,
      enabled: false,
      maxLength: 2000,
      open: false,
      category: null,
      message: '',
      email: '',
      website: '',
      busy: false,
      sent: false,
      error: ''
    }
  },
  async mounted() {
    if (!session.demo) return
    try {
      const state = await this.api.state()
      this.enabled = state.enabled === true
      if (state.maxLength) this.maxLength = state.maxLength
    } catch {
      this.enabled = false
    }
  },
  methods: {
    /**
     * Moves the keyboard focus to one of the form's elements once it is rendered.
     * @param {'message'|'toggle'} name - the `ref`
     */
    focus(name) {
      this.$nextTick(() => /** @type {HTMLElement|undefined} */ (this.$refs[name])?.focus())
    },
    show() {
      this.open = true
      this.focus('message')
    },
    close() {
      this.open = false
      this.focus('toggle')
    },
    reset() {
      this.sent = false
      this.focus('message')
    },
    async submit() {
      if (!this.message.trim()) return
      this.busy = true
      this.error = ''
      try {
        await this.api.send({
          message: this.message,
          category: this.category,
          email: this.email.trim(),
          page: this.$route?.path ?? window.location.pathname,
          language: this.$i18n.locale,
          website: this.website
        })
        this.sent = true
        this.message = ''
        this.category = null
        this.email = ''
      } catch (err) {
        this.error = errorText(err?.response?.data) || this.$t('feedback.failed')
      } finally {
        this.busy = false
      }
    }
  }
}
</script>

<style scoped>
.feedback {
  position: fixed;
  right: var(--space-4);
  bottom: var(--space-4);
  z-index: var(--z-sticky);
  display: flex;
  flex-direction: column-reverse;
  align-items: flex-end;
  gap: var(--space-2);
}
.feedback-toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: none;
  border-radius: var(--radius-round);
  background: var(--color-primary);
  color: var(--color-on-primary);
  cursor: pointer;
  box-shadow: var(--shadow-md);
  font: inherit;
}
.feedback-toggle:hover { background: var(--color-primary-hover); }
.feedback-toggle svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linejoin: round; }
.feedback-panel {
  width: min(340px, calc(100vw - 2 * var(--space-4)));
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-surface);
  /* it sits inside the navigation, whose light text it would inherit */
  color: var(--color-text);
  box-shadow: var(--shadow-lg);
}
.feedback-head { display: flex; justify-content: space-between; align-items: center; }
.feedback-head h2 { margin: 0; font-size: 1.05rem; }
.feedback-close { border: none; background: none; font-size: 1.4rem; line-height: 1; cursor: pointer; color: var(--color-text-muted); }
.feedback-categories { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.feedback-chip {
  display: inline-flex;
  align-items: center;
  padding: var(--space-1) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-round);
  cursor: pointer;
  font-size: 0.9em;
}
.feedback-chip input { position: absolute; opacity: 0; pointer-events: none; }
.feedback-chip.selected { border-color: var(--color-primary); background: var(--color-primary-soft); }
.feedback-field { display: flex; flex-direction: column; gap: var(--space-1); }
.feedback-field textarea, .feedback-field input {
  width: 100%;
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  font: inherit;
  resize: vertical;
}
.feedback-count { align-self: flex-end; font-size: 0.8em; color: var(--color-text-muted); }
.feedback-label { font-size: 0.9em; color: var(--color-text-muted); }
.feedback-note { margin: 0; font-size: 0.8em; color: var(--color-text-muted); }
.feedback-error { margin: 0; color: var(--color-danger); }
.feedback-thanks { margin: 0; }
.feedback-trap { position: absolute; left: -10000px; width: 1px; height: 1px; opacity: 0; }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }

/* phone: the button sits in the header, the form opens below it over the full width */
@media (max-width: 760px) {
  .feedback { position: static; margin-left: auto; }
  .feedback-toggle { background: transparent; color: var(--color-on-nav); box-shadow: none; padding: var(--space-2); }
  .feedback-toggle:hover { background: var(--color-nav-hover); }
  .feedback-toggle-label { display: none; }
  .feedback-panel {
    position: fixed;
    top: 60px;
    left: var(--space-2);
    right: var(--space-2);
    width: auto;
    z-index: var(--z-modal);
  }
}
</style>

<style>
/* the introductory tour has the screen: no button over its popovers */
body.driver-active [data-testid="demo-feedback"] { display: none; }
</style>
