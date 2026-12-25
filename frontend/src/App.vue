<template>
  <div class="app">
    <nav class="navbar" :aria-label="$t('nav.main')">
      <router-link class="nav-title" to="/" :aria-label="$t('nav.homeLabel')">Billery</router-link>
      <div class="search-wrapper">
        <button class="search-btn" type="button" :aria-label="$t('nav.openSearch')" @click="showSearch = true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
            <circle cx="11" cy="11" r="8"/>
            <path d="M21 21l-4.35-4.35"/>
          </svg>
          <span>{{ $t('nav.search') }}</span>
          <kbd>⌘K</kbd>
        </button>
      </div>
      <div class="nav-links" data-tour="nav">
        <router-link to="/" class="nav-dashboard-link">{{ $t('nav.dashboard') }}</router-link>
        <router-link to="/customers" data-tour="nav-customers">{{ $t('nav.customers') }}</router-link>
        <router-link to="/invoices" data-tour="nav-documents">{{ $t('nav.documents') }}</router-link>
        <router-link to="/articles-services" data-tour="nav-catalog">{{ $t('nav.catalog') }}</router-link>
        <router-link to="/settings" :class="{ 'router-link-active': Boolean($route.meta.settings) }" data-tour="nav-settings">{{ $t('nav.settings') }}</router-link>
      </div>
      <AccountMenu v-if="session.mode === 'saas' && session.status === 'ready'" />
      <DemoFeedback v-if="session.demo" />
      <SaasFeedback v-else-if="session.mode === 'saas' && session.status === 'ready'" :key="session.activeTenantId ?? undefined" badge />
    </nav>
    <nav class="mobile-bottom-nav" data-tour="nav-mobile" :aria-label="$t('nav.mainMobile')">
      <router-link to="/" exact-active-class="router-link-exact-active" class="mobile-nav-link" :aria-label="$t('nav.dashboard')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/></svg>
        <span>{{ $t('nav.start') }}</span>
      </router-link>
      <router-link to="/customers" class="mobile-nav-link" data-tour="nav-mobile-customers" :aria-label="$t('nav.customers')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="9" cy="8" r="3.5"/><path d="M2.5 20v-1.5a6.5 6.5 0 0 1 13 0V20zM16 5a3.5 3.5 0 0 1 0 6.8M18 14a5.5 5.5 0 0 1 3.5 5.1V20h-4"/></svg>
        <span>{{ $t('nav.customers') }}</span>
      </router-link>
      <router-link to="/invoices" class="mobile-nav-link" data-tour="nav-mobile-documents" :aria-label="$t('nav.documents')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 2.75h8l4 4V21H6zM14 3v5h5M9 12h6M9 16h6"/></svg>
        <span>{{ $t('nav.documents') }}</span>
      </router-link>
      <router-link to="/articles-services" class="mobile-nav-link" data-tour="nav-mobile-catalog" :aria-label="$t('nav.catalog')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="m3 7 9-4 9 4-9 4zM3 7v10l9 4 9-4V7M12 11v10"/></svg>
        <span>{{ $t('nav.catalog') }}</span>
      </router-link>
      <router-link to="/settings" :class="['mobile-nav-link', { 'router-link-active': Boolean($route.meta.settings) }]" data-tour="nav-mobile-settings" :aria-label="$t('nav.settings')">
        <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="m19.4 15 .1.1 1.4 1.1-1.4 2.4-1.7-.6a8 8 0 0 1-1.7 1l-.3 1.8h-2.8l-.3-1.8a8 8 0 0 1-1.7-1l-1.7.6-1.4-2.4 1.4-1.1a7 7 0 0 1 0-2l-1.4-1.1 1.4-2.4 1.7.6a8 8 0 0 1 1.7-1l.3-1.8h2.8l.3 1.8a8 8 0 0 1 1.7 1l1.7-.6 1.4 2.4-1.4 1.1a7 7 0 0 1 0 2Z"/></svg>
        <span>{{ $t('nav.settingsShort') }}</span>
      </router-link>
    </nav>
    <div v-if="session.demo" class="demo-banner" role="note" data-testid="demo-banner">
      <span><strong>{{ $t('demo.label') }}</strong> – {{ $t('demo.notice') }}</span>
      <button type="button" class="btn btn-primary btn-small" data-testid="demo-guided" @click="startGuidedTour">{{ $t('demo.startGuided') }}</button>
      <button type="button" class="btn btn-secondary btn-small" data-testid="demo-tour" @click="startTour">{{ $t('demo.restartTour') }}</button>
      <!-- the operator of a public demo names itself (#36) -->
      <span v-if="session.legal.imprintUrl || session.legal.privacyUrl" class="demo-legal">
        <a v-if="session.legal.imprintUrl" :href="session.legal.imprintUrl" target="_blank" rel="noopener noreferrer" data-testid="demo-imprint">{{ $t('legal.imprint') }}</a>
        <a v-if="session.legal.privacyUrl" :href="session.legal.privacyUrl" target="_blank" rel="noopener noreferrer" data-testid="demo-privacy">{{ $t('legal.privacy') }}</a>
      </span>
    </div>
    <UpdateBanner v-if="session.mode !== 'saas' && !session.demo" />
    <RecurringDraftsBanner v-if="session.status === 'ready'" />
    <!-- SaaS: the owner accepts a new version of the operator's terms / AV-Vertrag (#36) -->
    <LegalNotice v-if="session.mode === 'saas' && session.status === 'ready'" />
    <main>
      <NoTenantNotice v-if="session.status === 'no-tenant'" />
      <router-view v-else />
    </main>
    <SpotlightSearch :is-open="showSearch" @close="showSearch = false" />
    <GuidedTourBar />
    <ToastHost />
    <ConfirmHost />
    <!-- the first start (utils/tour/firstRun.ts): language, then the tour, then the company data -->
    <WelcomeLanguageDialog v-if="askLanguage" @done="languageChosen" />
    <OwnerModal
      v-model:visible="offerOwner"
      :title="$t('onboarding.ownerTitle')"
      :intro="$t('onboarding.ownerIntro')"
      :cancel-label="$t('onboarding.later')"
    />
  </div>
</template>

<script>
import SpotlightSearch from './components/shell/SpotlightSearch.vue'
import AccountMenu from './components/shell/AccountMenu.vue'
import NoTenantNotice from './components/shell/NoTenantNotice.vue'
import { session } from './services/platform/session.js'
import WelcomeLanguageDialog from './components/shell/WelcomeLanguageDialog.vue'
import UpdateBanner from './components/shell/UpdateBanner.vue'
import RecurringDraftsBanner from './components/shell/RecurringDraftsBanner.vue'
import SaasFeedback from './components/settings/help/SaasFeedback.vue'
import DemoFeedback from './components/shell/DemoFeedback.vue'
import LegalNotice from './components/shell/LegalNotice.vue'
import OwnerModal from './components/masterdata/OwnerModal.vue'
import GuidedTourBar from './components/shell/GuidedTourBar.vue'
import ToastHost from './components/ui/ToastHost.vue'
import ConfirmHost from './components/ui/ConfirmHost.vue'
import { maybeStartTour, runGuidedTour, runTour } from './utils/tour/tour.js'
import { shouldAskLanguage, shouldOfferOwner } from './utils/tour/firstRun.ts'

export default {
  name: 'App',
  components: { SpotlightSearch, AccountMenu, NoTenantNotice, WelcomeLanguageDialog, OwnerModal, UpdateBanner, RecurringDraftsBanner, DemoFeedback, SaasFeedback, LegalNotice, GuidedTourBar, ToastHost, ConfirmHost },
  data() {
    return {
      showSearch: false,
      session,
      askLanguage: false,
      offerOwner: false,
      /** Resolves the wait for the language dialog. */
      onLanguageChosen: null
    }
  },
  mounted() {
    window.addEventListener('keydown', this.handleKeydown)
    this.firstRun().catch(error => console.warn('First start not completed', error))
  },
  beforeUnmount() {
    window.removeEventListener('keydown', this.handleKeydown)
  },
  methods: {
    /**
     * The first start (utils/tour/firstRun.ts): asks for the language while none is stored, then the
     * introductory tour starts by itself (rules in utils/tour/tour.js), and when it is over the company
     * data are offered if there are none.
     */
    async firstRun() {
      await this.$router.isReady()
      if (shouldAskLanguage()) {
        await new Promise(resolve => {
          this.onLanguageChosen = resolve
          this.askLanguage = true
        })
      }
      await maybeStartTour(this.$router, { onFinished: () => this.offerOwnerIfMissing() })
    },
    /** The welcome dialog is done: the tour may start. */
    languageChosen() {
      this.askLanguage = false
      if (this.onLanguageChosen) this.onLanguageChosen()
      this.onLanguageChosen = null
    },
    async offerOwnerIfMissing() {
      this.offerOwner = await shouldOfferOwner()
    },
    /** "Tour erneut starten" in the demo banner. */
    startTour() {
      runTour(this.$router)
    },
    /** Interactive first steps from the demo banner (#78). */
    startGuidedTour() {
      runGuidedTour(this.$router)
    },
    handleKeydown(e) {
      if ((e.metaKey || e.ctrlKey) && e.key === 'k') {
        e.preventDefault()
        this.showSearch = true
      }
    }
  }
}
</script>

<style>
* { margin: 0; padding: 0; box-sizing: border-box; }
body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
.app { min-height: 100vh; min-height: 100dvh; display: flex; flex-direction: column; }
.navbar { background: var(--color-nav); color: var(--color-on-nav); padding: 15px clamp(16px, 2vw, 30px); display: flex; align-items: center; gap: clamp(12px, 1.5vw, 24px); }
.nav-title { flex: 1 1 auto; min-width: 0; color: var(--color-on-nav); text-decoration: none; font-size: 1.5em; font-weight: 700; white-space: nowrap; transition: opacity 0.2s; }
.nav-title:hover { opacity: 0.8; }
.search-wrapper { flex: 0; display: flex; justify-content: center; }
.nav-links { display: flex; gap: clamp(4px, 0.8vw, 16px); align-items: center; flex: 1 1 auto; justify-content: flex-end; min-width: 0; }
.nav-links a { color: var(--color-on-nav); text-decoration: none; padding: 8px clamp(8px, 1vw, 16px); border-radius: 4px; white-space: nowrap; transition: background 0.3s; }
.nav-links a:hover { background: var(--color-nav-hover); }
.nav-links a.router-link-active { background: var(--color-primary); }
.nav-dashboard-link { display: none; }
.mobile-bottom-nav { display: none; }

.search-btn {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--color-nav-hover);
  border: 1px solid var(--color-nav-hover-strong);
  color: var(--color-on-nav);
  padding: 6px 12px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 14px;
  transition: background 0.2s;
}

.search-btn:hover {
  background: var(--color-nav-hover-strong);
}

.search-btn svg {
  width: 16px;
  height: 16px;
}

.search-btn kbd {
  font-size: 11px;
  padding: 2px 6px;
  background: var(--color-nav-kbd);
  border-radius: 4px;
  font-family: inherit;
}

.demo-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: var(--space-2) var(--space-4);
  padding: var(--space-2) var(--space-4);
  background: var(--color-warning-soft);
  color: var(--color-warning-text);
  border-bottom: 1px solid var(--color-warning-border);
  font-size: var(--font-size-sm);
  text-align: center;
}

.demo-legal { display: inline-flex; gap: var(--space-3); }
.demo-legal a { color: inherit; }

.app > main { flex: 1; display: flex; flex-direction: column; width: 100%; max-width: 1600px; min-width: 0; margin: 0 auto; }
.app > main > * { width: 100%; }
.app > main .nav-destination-page-title {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}
/* position: relative keeps absolutely positioned content (a .visually-hidden column label) inside the
   scroll box; without it such an element sat at the table's far edge and widened the whole page. */
.table-scroll { position: relative; width: 100%; max-width: 100%; overflow-x: auto; overscroll-behavior-inline: contain; -webkit-overflow-scrolling: touch; }
.table-scroll:focus-visible { outline: 2px solid var(--color-primary); outline-offset: 2px; }
.data-table tbody tr.clickable-row { cursor: pointer; }
.data-table tbody tr.clickable-row:hover { background-color: var(--color-primary-soft); }
.data-table tbody tr.clickable-row:focus-visible { outline: 2px solid var(--color-primary); outline-offset: -2px; }

/* The full navbar keeps its current layout until its links need more room. */
@media (max-width: 1100px) {
  .navbar { padding: 12px 18px; gap: 12px; }
  .search-wrapper { display: none; }
  .nav-links { gap: 4px; }
  .nav-links a { padding: 8px 10px; }
}

/* If the brand no longer fits, expose Dashboard as a regular route link. */
@media (max-width: 850px) and (min-width: 761px) {
  .nav-title { display: none; }
  .nav-dashboard-link { display: inline-flex; }
  .nav-links { justify-content: center; }
}

/* Constrained screens use a five-destination bottom bar instead of shrinking text. */
@media (max-width: 760px) {
  .navbar {
    display: flex;
    min-height: 52px;
    padding: 10px 16px;
    justify-content: center;
    border-bottom: 1px solid var(--color-nav-hover);
  }
  .nav-title { flex: 0 1 auto; font-size: 1.25rem; }
  .search-wrapper,
  .nav-links { display: none; }
  .app > main { padding-bottom: calc(76px + env(safe-area-inset-bottom, 0px)); }
  .table-scroll:not(.table-scroll--compact) > .data-table { min-width: 680px; }
  .table-scroll--compact > .data-table { min-width: 520px; }
  .table-scroll > .items-table { min-width: 600px; }
  .mobile-bottom-nav {
    position: fixed;
    z-index: 100;
    inset: auto 0 0;
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    align-items: stretch;
    padding: 6px 4px calc(6px + env(safe-area-inset-bottom, 0px));
    border-top: 1px solid var(--color-border-strong);
    background: var(--color-surface);
    box-shadow: var(--shadow-up);
  }
  .mobile-nav-link {
    display: flex;
    min-width: 0;
    min-height: 52px;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 3px;
    border-radius: 8px;
    color: var(--color-text-muted);
    font-size: 10px;
    font-weight: 600;
    line-height: 1.1;
    text-decoration: none;
    white-space: nowrap;
    -webkit-tap-highlight-color: transparent;
  }
  .mobile-nav-link svg {
    width: 19px;
    height: 19px;
    flex: 0 0 auto;
    fill: none;
    stroke: currentColor;
    stroke-width: 1.7;
    stroke-linecap: round;
    stroke-linejoin: round;
  }
  .mobile-nav-link:first-child svg rect { fill: currentColor; stroke: none; }
  .mobile-nav-link:not(:first-child).router-link-active,
  .mobile-nav-link.router-link-exact-active {
    color: var(--color-primary-hover);
    background: var(--color-primary-soft);
  }
  .mobile-nav-link:focus-visible,
  .nav-title:focus-visible,
  .nav-links a:focus-visible,
  .search-btn:focus-visible {
    outline: 3px solid var(--color-primary-border);
    outline-offset: 2px;
  }
}
</style>
