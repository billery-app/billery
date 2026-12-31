<template>
  <div class="card help-card" data-testid="help-faq">
    <h3 class="help-heading">{{ $t('faq.heading') }}</h3>
    <div class="faq-list">
      <details v-for="id in questions" :key="id" class="faq-item" :data-testid="`faq-${id}`">
        <summary>{{ $t(`faq.items.${id}.q`) }}</summary>
        <p>{{ $t(answerKey(id)) }}</p>
      </details>
    </div>
    <h3 class="help-heading">{{ $t('faq.docsHeading') }}</h3>
    <ul class="faq-links">
      <li v-for="link in links" :key="link.id">
        <a :href="link.url" target="_blank" rel="noopener noreferrer" :data-testid="`faq-link-${link.id}`" @click="openInApp($event, link.url)">{{ $t(`faq.links.${link.id}`) }}</a>
      </li>
    </ul>
  </div>
</template>

<script>
import { canExportGobd } from '../../../utils/roles.ts'
import { isSaas, session } from '../../../services/platform/session.js'
import { isDesktopApp, openHelpPage } from '../../../services/platform/desktopApp.ts'

/** Every question, in the order shown; `backup` only where the installation backs up itself. */
const QUESTIONS = ['issue', 'correct', 'payment', 'logo', 'einvoice', 'roles', 'export', 'backup', 'numbers']

/**
 * Einstellungen → App & Hilfe → Hilfe → "Häufige Fragen" (#18): short answers to the main flows (issuing,
 * correcting, payments, logo, e-invoice, GoBD export, backup, numbering) and links to the user guide and
 * Verfahrensdokumentation template.
 */
export default {
  name: 'HelpFaq',
  computed: {
    questions() {
      // SaaS: the operator backs up; the demo is reset anyway
      const backsUp = !isSaas() && !session.demo
      return QUESTIONS.filter(id => {
        if (id === 'roles') return isSaas()
        if (id === 'export') return canExportGobd()
        return id !== 'backup' || backsUp
      })
    },
    links() {
      return [
        { id: 'guide', url: 'https://billery.de/hilfe/' },
        { id: 'procedure', url: 'https://billery.de/hilfe/verfahrensdokumentation/' }
      ]
    }
  },
  methods: {
    /** Only the desktop app offers backup settings. Self-host users rely on the operator. */
    answerKey(id) {
      if (id === 'backup') return session.desktop ? 'faq.items.backup.desktop' : 'faq.items.backup.selfhost'
      return `faq.items.${id}.a`
    },
    /** The desktop window opens no link that leaves the app; the opener plugin does. */
    async openInApp(event, url) {
      if (isDesktopApp()) {
        event.preventDefault()
        await openHelpPage(url)
      }
    }
  }
}
</script>

<style scoped>
.help-card { display: flex; flex-direction: column; gap: var(--space-4); }
.help-heading { margin: 0; font-size: 1rem; color: var(--color-text); }
.faq-list { display: flex; flex-direction: column; border: 1px solid var(--color-border); border-radius: var(--radius-md); }
.faq-item { padding: var(--space-3) var(--space-4); border-bottom: 1px solid var(--color-border); }
.faq-item:last-child { border-bottom: none; }
.faq-item summary { cursor: pointer; font-weight: 600; }
.faq-item p { margin: var(--space-2) 0 0; color: var(--color-text-muted); line-height: 1.5; }
.faq-links { margin: 0; padding-left: var(--space-5); display: flex; flex-direction: column; gap: var(--space-1); }
</style>
