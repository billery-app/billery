import { createApp } from 'vue'
import './styles/tokens.css'
import './styles/base.css'
import './styles/components.css'
import App from './App.vue'
import { createAppRouter } from './router'
import { initAuth } from './services/platform/authService.js'
import { captureDesktopToken } from './services/platform/desktopToken.js'
import { applyLanguage, i18n, t } from './i18n/index.js'
import { loadLanguage } from './services/platform/preferencesService.js'
import DatevLinkPage from './views/DatevLinkPage.vue'

/** The tax adviser's page of a share link (#73); its token is the URL fragment. */
const DATEV_LINK_PATH = '/datev-link'

/**
 * The share-link page runs on its own: no sign-in (the token authorises), no router, no app shell
 * with company data. It sends no referrer, so the page address never leaves it; the language is
 * the browser's (German unless it asks for English).
 */
function startDatevLinkPage() {
  const referrer = document.createElement('meta')
  referrer.name = 'referrer'
  referrer.content = 'no-referrer'
  document.head.append(referrer)
  applyLanguage((navigator.language || '').toLowerCase().startsWith('en') ? 'en' : 'de')
  createApp(DatevLinkPage).use(i18n).mount('#app')
}

// Self-hosted installs mount at once. In SaaS mode the app first completes or starts the sign-in
// (a redirect to the identity provider) and mounts once the user and their tenants are known.
async function start() {
  if (window.location.pathname === DATEV_LINK_PATH) {
    startDatevLinkPage()
    return
  }
  captureDesktopToken() // the desktop window's secret, before anything reads the address
  try {
    await initAuth()
  } catch (error) {
    console.error('Sign-in could not be started', error)
    showStartError()
    return
  }
  // the stored interface language before the first paint (German if none or unreadable, #15)
  await loadLanguage()
  const app = createApp(App)
  app.use(i18n)
  // Created after initAuth: see createAppRouter.
  app.use(createAppRouter())
  app.mount('#app')
}

/**
 * The app could not start (the sign-in failed). Shown with the design system's card and button,
 * built from DOM nodes (no HTML string), with a way to try again.
 */
function showStartError() {
  const card = document.createElement('div')
  card.className = 'card start-error'
  card.setAttribute('role', 'alert')
  const title = document.createElement('h1')
  title.textContent = t('startError.title')
  const text = document.createElement('p')
  text.textContent = t('startError.text')
  const retry = document.createElement('button')
  retry.type = 'button'
  retry.className = 'btn btn-primary'
  retry.textContent = t('startError.retry')
  retry.addEventListener('click', () => window.location.assign('/'))
  card.append(title, text, retry)
  document.getElementById('app').replaceChildren(card)
}

start()
