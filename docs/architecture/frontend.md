# Frontend

> **Status:** chapter 3 of the `docs/architecture/` series.
> **Audience:** contributors and maintainers.
> **Scope:** Vue 3 application structure, router, service layer, the editor
> subsystem, and the two variable registries that drive the template engine.
> For the higher-level system view see [`overview.md`](./overview.md). For
> the block-by-block template mechanics see
> [`template-system.md`](./template-system.md).

## Source layout

Source root: `frontend/src/`.

```
main.js                 createApp + router + mount; imports the three stylesheets below
styles/                 design system: tokens.css, base.css, components.css
App.vue                 nav bar, global Cmd+K search, <router-view>
router/                 Vue Router config
views/                  one component per top-level route
components/             components, by area (#84)
  documents/            the document form and view and their parts (DocumentModal, DocumentViewModal,
                        DocumentHistory, DocumentPayments, DocumentLayoutSection, InvoiceItemRow, ConvertModal, SendMailModal,
                        QuickPayButton, OverdueInvoices, RecurringPlanModal)
  editor/               the template editor (TemplateEditor with EditorHeader, WorkspaceTabs, EditorSidebar),
                        its page (TemplateCanvas with PreviewToolbar, CanvasBlock, IssuesBar), panels
                        (DesignPanel, BlockOutline, BlockLibrary, BlockConfigPanel, VariableTextInput,
                        VariablePicker), dialogs (PdfPreviewDialog, UnsavedChangesDialog) and its
                        composables (useBlockEditing, useEditorShortcuts, useTemplatePreview,
                        usePdfPreview, useSheetDrop)
  template/             template management pieces (TemplateStartModal, TemplateThumbnail)
  settings/             the areas of Einstellungen (*Settings.vue); help/ holds the help page's parts
  masterdata/           customers, articles and services, the company data (pickers and dialogs)
  shell/                around every page: navigation menu, banners, notices, tour bar, Cmd+K search
  ui/                   shared building blocks: the hosts of toasts and confirmations, ActionMenu
services/               the API clients
  api/                  one client per resource (invoiceService, customerService, …)
  platform/             axios setup, sign-in, session, errors, desktop shell, preferences, updates
  tour/                 the tours' state on the server
utils/                  pure logic, by area; vat.ts mirrors the backend VAT rules for editor totals
  template/             blocks, their registry and validation, preview, CSS, variables
  documents/            status rules, items, VAT, conversion, exchange, number schemes
  tour/                 the tours and the first start
  (top level)           formatting, dates, sanitising and small helpers used everywhere
composables/            reusable composition functions (useDocumentType, useUnsavedChangesGuard, useHistory)
data/                   static lookup tables (documentTypes)
```

The code moves to TypeScript step by step (#39). `npm run typecheck` (`vue-tsc` on
`tsconfig.json`) checks the `.ts` files and, through `checkJs`, the JavaScript and the components,
where JSDoc annotations are the types. **TypeScript already:** the core modules other code builds
on: `utils/template/blockRegistry.ts` (with the types `Block`, `BlockType`, `FieldDefinition`,
`RenderContext`), `blockModel.ts`, `blockValidation.ts`, `documentExchange.ts`, `previewData.ts`,
`invoiceVariables.ts`, `variableRegistry.ts`, all modules in `utils/documents/` (including
`documentConversion.ts` and `equipmentAmortisation.ts`), `searchResults.ts`, `useSearch.ts`,
`guidedTour.ts`, the small helpers `utils/addressFields.ts`, `customerName.ts` (the display name of a customer, person or company, #119), `dom.ts`, `fileValidation.ts`,
`helpers.ts`, `roles.ts`, `route.ts`, `sanitize.ts`, the composables `useHistory.ts` and
`useUnsavedChangesGuard.ts`, and `data/documentTypes.ts`. New modules are written in TypeScript; a JavaScript file is converted when
it is changed anyway, the large Options API components last. Imports name the file with its
extension, `.ts` included (`allowImportingTsExtensions`). Of the strict options, `noImplicitThis`,
`strictBindCallApply`, `strictFunctionTypes` and `alwaysStrict` are on for everything; the
second half of `npm run typecheck` runs full `strict` mode on the TypeScript modules and
the Vue components and JavaScript services listed in `tsconfig.strict.json`. The services opt in
with `// @ts-check` because that configuration leaves `checkJs` off for their other JS dependencies.
Components can be written with `<script setup lang="ts">` (ESLint hands their script to the
TypeScript parser; `CompanyExportSettings.vue` is the first). `strictNullChecks` and
`noImplicitAny` for the remaining JavaScript and components follow (about 550
and 700 findings, most in the large components), then the spec files. Shared JSDoc types for components are in `src/types.js`
(names pointing at the real types); `utils/dom.ts`
(`inputValue($event)`, `inputChecked($event)`) and `utils/route.ts` (`param`, `numberParam`) give
templates and views typed access to `$event.target` and the router's parameters. ESLint
(`eslint.config.js`, `npm run lint`) runs the recommended rules and `eslint-plugin-vue`'s
`flat/recommended` without its layout rules, and typescript-eslint's recommended rules for `.ts`
files. The `@` import alias maps to `./src` (see `tsconfig.json`); use it for any non-trivial import
path.

## Languages (#15)

The user interface speaks German (default and fallback) and English; documents, mail templates
and XRechnung stay German. `src/i18n/index.js` creates vue-i18n (Composition mode, `$t` injected
into every component) and offers `t()` for code outside components and `applyLanguage()`, which
also sets `<html lang>`. The messages live in `src/locales/de.json` and `en.json` with the same keys
(`locales.spec.js` compares them, finds keys the code uses but the files lack, empty messages and
messages that do not compile; `@`, `{`, `}` and `|` are message syntax and are written `{'@'}`).
`main.js` applies the stored language before mounting (`loadLanguage` →
`GET /api/preferences`; German if none or unreadable). Einstellungen → App & Hilfe → Sprache
(`LanguageSettings.vue`) stores a new choice (`PUT /api/preferences`) and switches at once: per
installation in self-host and desktop, per user in SaaS. Texts read outside a template at run
time (the settings area titles in `settingsAreas.js`, the tour stations in `utils/tour/tour.js`) are
getters over `t()`, so they follow a switch without a reload. ESLint checks every `$t` / `t` key
(`@intlify/vue-i18n/no-missing-keys`) and keeps every template free of hard-coded text
(`no-raw-text`, every `.vue` file). The whole interface is in the message files: app shell,
views, settings, dialogs, both tours and the template editor. `data/documentTypes.ts` gives each
type getters (`label`, `plural`, `newLabel`, `listTitle`, …) over `t()`; only its `title` stays a
fixed German word, because the PDF prints it (`blockRegistry.documentTitle`). The block registry
(`utils/template/blockRegistry.ts`) keeps its German editor texts in the source: they are the words of the
DOCX / ODT exchange (`exchangeName` / `exchangeLabel`, read by `utils/documents/documentExchange.ts`, so a
file exported in English imports anywhere), and `localizeRegistry` turns the displayed `name`,
`description`, `label`, `help` and `placeholder` into getters over `blocks.*`; `de.json` must hold
the same German text (`blockRegistry.spec.js`). Variable labels, chip labels and picker groups are
`variables.*` (the variable names stay German ids). Stored or printed data stays German: what the
renderers print, default units (`Stk`, `Std`), payment methods, legal notes, sample data of the
preview. The backend's messages arrive with a code and are shown in the interface language
(`services/platform/apiErrors.ts`, see Errors below).
Amounts and dates keep the German format in both languages (the business runs in Germany).
**A further language** is drafted with DeepL: `node scripts/translate-locale.mjs <code>` reads
`de.json` and writes `<code>.json` (only missing keys; `--all` for everything, `--out` for a
comparison file), hides the vue-i18n syntax from the translation and refuses a result whose
placeholders changed, applies the glossary `scripts/i18n-glossary/de-<code>.tsv`, keeps a German
initial capital and the exchange words of `scripts/i18n-glossary/keep.txt` in „…“. Short labels
(up to three words) go grouped by the screen area of their key, with the German neighbour texts as
a short plain context (a long one made DeepL leave words untranslated); a word that comes back
unchanged is asked once more with its direct neighbours. 429 answers are retried with a wait.
Compared with the hand-written English, about half the texts come out word for word the same and
none stays German; ambiguous short verbs ("Stornieren" a payment) still need a person. The key comes from `DEEPL_API_KEY` or `~/.config/billery/deepl.key`, never
from the repository; only our interface texts are sent, never customer data, and never from the
app or CI. The draft is reviewed by a speaker of the language before release; then the code goes
into `LANGUAGES` (`src/i18n/index.js`) and `locales.spec.js` checks it like the others.
`en.json` stays hand-written: it is the reference and the source of the glossary.

**Notices and questions** (#84): a message that needs no answer is a toast (`composables/useToast.ts`,
`showToast(message, { kind, action })`, shown by `ToastHost.vue`; an action such as "Rückgängig" runs once
and closes it; it stays while the pointer or focus rests on it), never `alert()`. A yes / no question is
`await askConfirm({ message, confirmLabel, danger })` (`composables/useConfirm.ts`, `ConfirmHost.vue`: the
agreeing button has the focus, Escape and the backdrop cancel), never `confirm()`. Both hosts are mounted
once in `App.vue`; without a host (a component mounted alone in a unit test) `askConfirm` falls back to
`window.confirm`, so such tests answer it as before. No `alert()` / `confirm()` is left in the SPA (#84);
destructive questions (delete, remove, close) pass `danger: true` and name the action
(`confirmLabel`).

**The line-item tree** of the document form (`form.items` of `DocumentModal`, lines with `children`)
is one reactive structure. `components/documents/InvoiceItemRow.vue` changes its line and its siblings only through
`utils/documents/itemTree.ts` (`setItemField`, `addChildItem`, `insertItemAfter`, `removeItemAt`;
`numberOrText` reads a number input like `v-model.number`), never by writing into its props
directly; copying the tree on every keystroke would gain nothing.

**Numbers and dates** in the interface go through `src/utils/format.ts` (`formatCurrency`,
`formatNumber`, `formatDate`, `formatDateTime`), never a local `Intl.NumberFormat('de-DE')` or
`toLocaleDateString('de-DE')`: it follows the interface language (German `1.234,56 €` /
`05.01.2026`, English `€1,234.56` / `05/01/2026`), treats `0` as a value (only `null`,
`undefined`, `''` and non-numbers give the fallback, `-` by default) and reads `YYYY-MM-DD` as that
local day. The document itself (PDF, XRechnung, the editor's preview in `blockRegistry.ts`) stays
German and does not use it.

## Application bootstrap

`main.js` first calls `initAuth()` (see "Sign-in (SaaS mode)" below), then creates the
app, creates the router (`createAppRouter()`) and mounts. The router must be created after
`initAuth`: the browser history reads the address when it is created, and `initAuth` replaces
the sign-in callback URL (`/auth/callback?code=…`) with the address the user came from. A router
created at import time navigated back to the callback URL, which has no route (an empty page
after every sign-in). Unknown paths redirect to the dashboard. No global component registration, no Pinia /
Vuex — state is local to views and modals, and shared state is held by the parent
view that's open; the only global state is `services/platform/session.js`. `session.desktop` (from
`GET /api/config`, `desktop: true` in the Tauri app) shows "Datensicherung" under "Daten & Export"
(`/settings/backup`, `BackupSettings.vue`, `services/api/backupService.js` → `/api/desktop/backups`): last backup with a
warning after 7 days, "Jetzt sichern", folder / number kept / backup on exit / encryption, and a
restore of a listed backup at the next start. Its calls carry the window's per-launch token (`services/platform/desktopToken.js`:
`main.js` moves `#desktop-token=…` from the address into `sessionStorage` before anything else
reads the address); a restore that would take out later documents comes back as 409 with the
counts and needs "Trotzdem wiederherstellen".

**Introductory tour (#14).** `utils/tour/tour.js` (driver.js, styled by `styles/tour.css` with the
design tokens) leads through five stations: navigation, catalog (`/articles-services?tab=articles`),
a new invoice (`/invoices?type=invoice`), offer to invoice and PDF (`?type=offer`), equipment and
amortisation (`?tab=equipment`). Each station opens its page with the router first and waits for
its `data-tour` element (the narrow layout points to the selects instead of the tabs; a missing
element shows the station in the middle). "Überspringen" and the × end it at any station.
`App.vue` calls `maybeStartTour` once the router is ready: in the **demo** (`session.demo`, from
`GET /api/config`) in every new browser session (`sessionStorage` marker), **self-host / desktop**
once per installation and only while it holds no documents (`GET/PUT /api/tour`,
`TourController`, `user_settings` `tour_seen` / `tour_every_session`), or in every session when
"Tour bei jedem Start zeigen" is on; **SaaS** once per user (`tourSeen` of `GET/PUT
/api/preferences`, `app_user.tour_seen`, saas migration `V12`; there is no tour endpoint). Every
way out ("Überspringen", ×, Escape, the overlay, "Fertig", a follow-up tour) ends the tour through
`startTour`'s own `stop()`, because driver.js reports `onDestroyed` only once a station's highlight
animation has finished: a quick skip would otherwise go unrecorded and the company form after the
first tour would not appear. `e2e/first-start.spec.js` walks the first start (language, tour, company
data) with the reads answered as a fresh installation. Einstellungen → App & Hilfe → Hilfe (`HelpSettings.vue`) starts it by hand and holds the switch
(self-host / desktop only); the demo banner has "Tour erneut starten". A second tour
(`TEMPLATE_TOUR_STEPS`, `runTemplateTour`) explains templates and editor in six stations; it
never starts by itself (Hilfe, "Kurz erklärt" on `/templates`, and "Vorlagen-Tour starten" in the
last station of the introductory tour, `followUp` of `startTour`, which ends the first tour as
seen) and stores nothing. Its stations
have a `prepare` hook: the editor stations open an invoice template (`data-tour="template-edit"`,
`data-document-type`), the list stations close the editor through its own "Abbrechen" (which asks
before discarding changes); the tools station points to the "Werkzeuge" button where the sidebar
is collapsed; the logo station (`data-tour="editor-logo"` in `DesignPanel.vue`) opens that drawer
(on a phone the tools tab) and waits for the logo box, and the preview station closes it again. The texts are constants:
driver.js renders them as HTML. In the demo the "Per E-Mail" action and the account form of the
mail settings are hidden (the server refuses them anyway). The e2e suite marks the tour as seen
and stores German as the language in `e2e/global-setup.js` and tests the tour in
`e2e/tour.spec.js`.

**Interactive first steps (#78) and linked suggestions (#79).** `utils/documents/itemSuggestions.ts` matches
services linked via `service.articleId` to articles in both directions while editing a document:
`InvoiceItemRow.vue` renders a quiet suggestion strip below a line (one click adds as a line or
sub-item, or dismisses for the session; never auto-added), and `DocumentModal.vue` floats matching
unadded entries to the top of the article/service pickers. Building on that, `utils/tour/guidedTour.ts`
and `components/shell/GuidedTourBar.vue` (mounted in `App.vue`, started directly via `"Interaktiv mitmachen"`
in the first or last station of the introductory tour, from Einstellungen → App & Hilfe → Hilfe, or the demo banner)
provide a non-blocking six-step walkthrough: set up the company owner (auto-completed if an owner
already exists), create a customer, create an article, create a service linked to it, create an offer
and adopt the suggested service, then accept and convert the offer into an invoice draft and preview
its PDF. Navigation and tab switches stay manual: the bar shows the next click and highlights the
corresponding nav link, tab button or control with `.billery-guided-target`. On completion, the user
can permanently remove any selected practice records from the database via `POST /api/tour/cleanup`
(`TourCleanupController` / `TourCleanupService`, GoBD-safe: issued bookkeeping documents can never be
deleted). **It deletes only what the walkthrough itself created:** while it runs, `services/tour/tourMarker.js`
makes `baseService` send `X-Billery-Tour: 1` with every `POST`; the backend's `tour/TourRecordAdvice`
notes the id of the record such a create request answers with (`tour/TourRecords`, one
`user_settings` row `tour_record:<kind>:<id>` each), and the cleanup ignores every other id it is sent,
so it never deletes what the normal endpoints would refuse (an accepted offer, someone's customer). The
walkthrough's offer goes only as a draft, or after its conversion together with its invoice draft in the
same transaction (refused and rolled back if that invoice was issued meanwhile). The company profile goes
only for a user who may manage it (SaaS: owner and administrator); for anyone else the whole cleanup is
refused with 403 and nothing is deleted.

**First start.** `App.vue` runs `firstRun()` once the router is ready, in this order
(`utils/tour/firstRun.ts`):

1. **Language:** while `GET /api/preferences` answers `language: null` (`hasChosenLanguage()`,
   set by `loadLanguage` in `main.js`; an unreadable answer never asks), `WelcomeLanguageDialog`
   asks for it, preselected from the browser (`browserLanguage`: the first browser language the
   app offers, English otherwise). Picking switches the dialog at once; "Weiter" stores it. If
   storing fails, the dialog says so and a second "Weiter" goes on (asked again next start).
2. **Tour:** `maybeStartTour` as above, with `onFinished`: called when the tour ends (finished or
   skipped), or after the templates tour when the user followed "Vorlagen-Tour starten".
3. **Company data:** then, if `GET /api/owners` is empty (`shouldOfferOwner`), `OwnerModal` opens
   with the first-start heading, an explanation and "Später" (`title`, `intro`, `cancelLabel`).
   Only in this chain after the tour that started by itself, never on every start: afterwards
   use the company menu in [settings](#settings-overview). The company name is required (the column is `NOT NULL`).

Not in the demo (its language is shared by every visitor and it has its data); in SaaS the
language is asked per account and only managers are offered the company profile.

`utils/roles.ts` maps memberships to capabilities. Components use `canWrite`, `canManage`,
`canManageTeam`, `canEditProfile`, `canExportGobd`, `canExportAuditPackage` and `canActAsOwner`. BOOKKEEPER can
work on documents. ACCOUNTANT (tax adviser) and READER have read-only access and skip
the automatic tour and recurring drafts banner. Only READER lacks the GoBD export and its
settings route. Company transfer requires OWNER. Self-host and desktop grant all capabilities.

**Company logo (#94).** The owner form (`OwnerModal`, also in the first start) has a logo field
(`OwnerLogoField.vue`: upload through `/api/upload` like the editor's Design → Logo, preview,
remove) stored in `owner.logo_url`. When the logo changed, saving asks whether to use it in all
default templates, or, when it was removed, whether to remove it there too (`askConfirm`).
`utils/companyLogo.ts > applyLogoToDefaultTemplates` then reads every default template that is
not document-specific, sets the logo with the editor's own `applyLogo` (a header block is added
where there is none) and writes the whole template back. Nothing changes without that answer:
templates keep their own copy of the logo, and issued documents their frozen HTML.

`App.vue` is the shell:

- A `<nav class="navbar">` with the app title, the search button (which
  opens `SpotlightSearch.vue`), and links to the main routes
  (`/customers`, `/invoices`, `/articles-services`).
- An "Einstellungen" `router-link` to the [settings overview](#settings-overview) at `/settings`.
- `UpdateBanner` shows "Billery x.y.z ist verfügbar" under the navigation, dismissed per version
  (`localStorage`). `RecurringDraftsBanner` shows unseen drafts from recurring plans, dismissed on
  the server (`POST /api/recurring-plans/seen`).
- An `AccountMenu` at the end of the navbar, only in SaaS mode, with actions only: the tenant
  switcher (more than one company), company creation, open invitations to accept, sign-out. Who is signed in, the
  active company and the role are shown in Einstellungen → Unternehmen & Konto → Konto (`AccountSettings`, every role),
  where users can also switch or create companies. Both entry points and the first sign-up in
  `NoTenantNotice` share `CreateTenantForm`. It requires each configured contract acceptance,
  sends the versions with the trimmed name via `teamService.createTenant` and calls `openTenant`
  on success. A rejected request leaves the form open with the server message.
- A `main` containing `<router-view />`, or the `NoTenantNotice` for a signed-in user
  without any tenant.
- A `SpotlightSearch` modal opened by the global `Cmd+K` / `Ctrl+K` shortcut in `App.vue`.

Navigation adapts to available viewport width: the full top bar includes the
brand, search button, and route links; below 1100px search is hidden, and
below 851px the brand is replaced by a Dashboard link. At 760px and narrower,
the top bar becomes a compact header with the brand centered; the fixed
five-destination bottom bar provides route navigation. The bottom bar accounts
for mobile safe areas and the page reserves space beneath its content so it does
not cover the last controls. Main content is capped at 1600px on
wide displays. Dense data tables remain scrollable within their labelled table
regions on narrow screens; list filters and modal forms wrap or stack for
touch-sized controls. Page titles that duplicate a primary navigation
destination are visually hidden at all screen sizes while remaining available
to screen readers; detail-page and dialog headings remain visible. The document
list and Catalog use matching segmented button groups on larger screens and
labeled native selectors on phones for their respective document and catalog
categories. Rows in the document, customer, owner, Catalog, search, dashboard,
and customer-detail lists are keyboard-focusable and open the row's primary
view or edit experience when selected. Row-specific secondary and destructive
actions are presented inside that experience rather than in a crowded table
action column; modal action groups wrap within the dialog width on constrained
screens. Standalone controls within a row (such as equipment usage) keep their
own click behavior.
The Catalog's equipment table shows the amortisation per piece of equipment
(`utils/documents/equipmentAmortisation.ts`): bar and percentage stop at 100 % and then
read "✓ amortisiert" (decided by the amounts, so 99.96 % never reads as done;
the API keeps the real `paybackPercent`), equipment without a purchase price
shows no bar, and a hint above the table (linked to the column header)
explains what counts: net revenue of linked services on fully paid invoices.
Clicking the value opens the usage dialog (`GET /api/equipment/{id}/usage`): a
wide (up to 1000 px) labelled dialog with a summary line, the lines and a sum
row; it closes with Escape and returns the focus to the cell.
The invoice / offer editor uses a viewport-bounded
dialog with equal-width form columns, line-item controls constrained to the
available width on phones and portrait-width tablets, a bounded scrolling
field area, and save/cancel actions fixed beneath it. On mobile, closing the
software keyboard restores the viewport scale captured before a text field
was focused, even if that field remains focused; leaving the field also
restores the captured scale. Moving between fields preserves that baseline.
Editable controls in the document and line-item editors use a 16px font at
widths up to 800px, avoiding iOS Safari's common automatic focus-zoom trigger;
the viewport reset handling remains as a fallback for browser-specific zoom.
That handling is `composables/useMobileKeyboardZoom.ts`: it detects the keyboard
by the VirtualKeyboard API's `geometrychange` where available, otherwise by the
visual viewport shrinking and growing again by 100px (a close counts once it
settled for 160ms), and pins the viewport meta to the captured scale for 600ms
before restoring the app's settings, so pinch zoom stays available.

## Router

The routes in `router/index.js` use `createWebHistory`.

| Path | View |
|------|------|
| `/` | `DashboardView` |
| `/customers` | `CustomersView` |
| `/customers/:id` | `CustomerDetailView` |
| `/invoices` | `InvoicesView` |
| `/articles-services` | `ArticlesServicesView` (catalog; `PriceAdjustModal` raises or lowers chosen prices by a percentage with a preview, `EquipmentUsageModal` lists where equipment is used, `EquipmentFormModal` edits a piece of equipment; the Pakete section is `ServicePackagesPanel`; `?tab=packages`, `?package=<id>` opens one) |
| `/owners` | `OwnersView` |
| `/templates` | `TemplatesView` |
| `/search` | `SearchView` |
| `/settings` | `SettingsView` (overview) |
| `/settings/<id>` (see [settings overview](#settings-overview)) | `SettingsAreaView` (`meta.area`; guard `guardSettingsArea`) |

The settings sub-pages are the only nested routes: `/settings` has no component of its own, so
the navbar's "Einstellungen" stays highlighted on every sub-page, and each sub-page has the
guard that sends an area not available in this mode or role back to the overview. Adding a new
top-level page is a one-line change plus a new view file.

### Settings overview

The overview (#150) uses equal-sized cards in three columns, two on tablets and one on phones.
Each card opens its group's sub-page directly at the first permitted tab. Groups with more than
one available area render Billery's pill tab bar (`SettingsGroupHeader.vue`) on screens wider
than 760 px and a labelled native select on phones; the header also renders the active tab's
description directly below the group heading. Single-area groups (such as *Firmendaten* in
self-host or *Wiederkehrende Rechnungen*) open without a tab bar. The six Noto
Emoji icons in `src/assets/settings/` ship with the licence and attribution in
`public/licenses/noto-emoji/`.

| Group id | Card | Tabs in order (subject to mode and role) |
|----------|------|------------------------------------------|
| `company` | Firmendaten (local) / Unternehmen & Konto (SaaS) | Firmendaten *(SaaS: + Konto, Team & Zugriff)* |
| `documents` | Dokumentvorlagen | Vorlagen & Layouts, Textbausteine, Nummernkreise, Mahnungen |
| `recurring` | Wiederkehrende Rechnungen | *(single screen, no tabs)* |
| `mail` | E-Mail-Versand | Absenderkonten, E-Mail-Vorlagen |
| `data` | Daten & Export | GoBD-Export, Firma exportieren, Firma importieren *(Desktop: + Datensicherung)* |
| `app` | App & Hilfe | Sprache, Updates, Hilfe, Impressum & Datenschutz |

Existing bookmarks to `/owners`, `/templates` and `/settings/<id>` still open their screens
directly with the matching group header and active tab. `/settings/mail?tab=templates` selects
the email templates tab; `/settings/export?tab=company-export` and `?tab=company-import` select
the transfer tabs for permitted roles. All settings screens share the "‹ Einstellungen" link to
the overview (`.back-link`, `styles/components.css`, `data-testid="settings-back"`).

- `SnippetSettings` and `RecurringSettings` are read-only for tax advisers and readers (#144, #71). A recurring plan
  can also be created from an invoice via "Mehr" → "Als Serie einrichten" (`RecurringPlanModal`).
- In SaaS, every role can view its own `AccountSettings`. Only owners and admins have
  `TeamSettings` and can manage company defaults in `NumberSchemeSettings` (#82), `MailSettings`
  (sender accounts and customer email templates, including one per reminder stage) and
  `DunningSettings` (deadlines, fees and letter text).
- `AuditPackageExport` shares the GoBD tab. Local users and SaaS managers can save the
  German working copy alone or in a ZIP with the GoBD archive and history. The tax adviser
  sees only the ZIP, bookkeepers and readers neither. Both downloads
  check the ZIP end record. The desktop app uses the folder endpoints instead.
- `ExportSettings` offers the GoBD export (`GobdExportSettings`). Only SaaS owners and local
  installations also see company transfers (#17, #76). `CompanyExportSettings` writes all data and
  files in the [company export format](../reference/company-export.md), optionally encrypted,
  to a browser download or a chosen desktop folder. `CompanyImportSettings` imports into an empty
  company, asking for a password when encrypted, then reloads. `BackupSettings` is desktop-only.
- The bottom-right corner of the overview shows the compact running version from `GET /api/config`
  (e.g. `v0.2.0` or `dev`), with a clickable `!` badge to `/settings/updates` in self-host and
  desktop whenever `UpdateBanner` / `UpdateSettings` report a newer release (`session.availableUpdate`).
  Updates (`UpdateSettings`, #54)
  controls update checks and compares installed and latest releases on self-host and desktop,
  with "Jetzt aktualisieren" on supported desktop builds. The demo has no update checks.
- `HelpSettings` includes tours, support and FAQs with links to the user guide and Verfahrensdokumentation
  template (`help/HelpFaq.vue`, `faq.*`). The logo answer covers company defaults and individual
  template overrides. The backup answer uses `session.desktop` to distinguish local backups
  from operator backups and company export on self-host. SaaS and demo hide this question. "Über diese Version"
  (`help/AboutVersion.vue`, #18) gives version, mode, AGPL licence and source link.
  `help/ThirdPartyLicenses.vue` loads third-party licences on request from `GET /api/about/licenses`
  (the JAR's CycloneDX SBOM via `about/ThirdPartyLicenses`, empty after an offline Maven build)
  and `third-party-licenses.json` (written by `vite-plugins/thirdPartyLicenses.js`).
- `LegalSettings` appears when the operator supplies at least one legal page in
  `GET /api/config` (`session.legal`, #36).

## Sign-in (SaaS mode)

A self-hosted install has no sign-in: `initAuth()` reads `GET /api/config`, sees
`{"mode": "selfhost"}` and the app mounts at once; no header is added to any call. With
the backend's `saas` profile the same call returns the OIDC settings of the identity
provider (`issuer`, `clientId`, `scope`, `audience`), and `services/platform/authService.js`:

1. creates an `oidc-client-ts` `UserManager` for the **authorization-code flow with
   PKCE**. The signed-in user, and with it the **access token, is kept in memory only**
   (`InMemoryWebStorage`); `sessionStorage` holds just the transient sign-in state (the
   PKCE verifier) for the redirect. Nothing is written to `localStorage` except the id of
   the last tenant. A page reload therefore signs in again, which the provider answers
   from its own session without a prompt; the page the user was on is kept in the
   sign-in `state` and restored after `/auth/callback`. A callback whose sign-in state is
   gone (the callback URL reloaded or restored from history, "No matching state found")
   starts one fresh sign-in instead of failing on that URL; a second failure in a row is
   reported (`billery.signinRetry` in `sessionStorage`);
2. reads `GET /api/me` (user, tenants, roles) and chooses the active tenant: the one used
   last time (`billery.tenant` in `localStorage`) if the user still belongs to it, else the
   first. Without any tenant `session.status` is `no-tenant` and `App.vue` shows
   `NoTenantNotice`;
3. adds `Authorization: Bearer ...` and `X-Tenant-Id` to every call through an
   interceptor of the shared `apiClient`. The token is renewed silently
   (`automaticSilentRenew`; the provider should issue refresh tokens to public clients, which
   is why the default scope contains `offline_access`). Without a refresh token
   `oidc-client-ts` loads `/auth/callback` in a hidden iframe: there `initAuth` only hands
   the response to the parent (`signinSilentCallback`) and mounts nothing, and the backend
   lets the same origin frame that one page (`frame-ancestors 'self'`, `X-Frame-Options:
   SAMEORIGIN`; every other page keeps `'none'` / `DENY`). A **401** triggers one silent
   renewal and one repeat of the call; if the renewal fails the browser is sent to sign in
   again, and a second 401 after the renewal is reported instead of looping. A **403**
   refreshes memberships, roles and company status once per page load. The tab keeps its
   tenant ID and leaves the shared `localStorage` choice untouched. If membership was lost,
   the tab reloads once. Until the old page goes away, requests still carry its original
   tenant ID. Only the new page selects a tenant as in step 2;
4. lets a user **without a tenant** accept an invitation or create a company (`NoTenantNotice`, `teamService`, then `openTenant` stores the new tenant and reloads), lets a user **with** a tenant accept further invitations under "Einladungen" in `AccountMenu`, and lets owners and admins manage members, invitations and the closing of the tenant in Settings (`TeamSettings`, built from the shared classes `.settings-section` / `.section-title`, `.card`, `.data-table`, `.form-control`, `.btn`; the offered roles follow the acting role, the backend enforces the same rules); after an invitation it says whether the mail went out and, if not, how to tell the person;
5. switches tenants in `AccountMenu` or Einstellungen → Unternehmen & Konto → Konto (`setActiveTenant`): the choice is
   stored and the page reloads, so nothing of the previous tenant stays on screen;
6. shows a card with "Erneut versuchen" (`main.js`, `.start-error`) when the sign-in cannot be
   started at all.

All SaaS screens (`AccountMenu`, `AccountSettings`, `TeamSettings`, `NoTenantNotice`, the start
error) use the shared design-system classes (`.card`, `.form-control`, `.btn`, `.badge`,
`.settings-section` / `.section-title`).

The SPA is a public client: no secret is involved, and `/api/config` is open.

## Service layer

`src/services/` is the only place that talks to the API. The pattern is
identical for every resource:

- `baseService.js` exports a shared `apiClient` (an `axios.create` with
  `baseURL: ${VITE_API_BASE_URL || window.location.origin}/api`, see `apiBase.js`; in SaaS
  mode its interceptors add the token and tenant and handle 401/403). When
  `VITE_API_BASE_URL` is empty (e.g. when the backend hosts the SPA from
  the same origin), it falls back to `window.location.origin`, so requests
  go to the same host that served the page.
- `BaseService` is a thin wrapper that adds the four HTTP verbs and a
  consistent `handleError` that pulls the server-side error message out of
  the response body.
- Every resource service (`customerService.js`, `invoiceService.js`, …)
  imports `BaseService` and exposes named methods like `getAll()`,
  `getById(id)`, `create(dto)`, `update(id, dto)`, `delete(id)`. There's
  no shared interface — each service is free to add resource-specific
  methods (e.g. `invoiceService.generatePdf(id)`).

Binary downloads use `responseType: 'blob'` on the shared `apiClient`
(e.g. `invoiceService` PDFs, `templateService.previewPdf` for the
template editor's PDF preview). Logo uploads go through
`uploadService.uploadLogo`.

### Typed API (#39, step 2)

The services' parameters and answers carry the backend's own types. `src/api/schema.d.ts` is
generated from the OpenAPI spec of the self-host build and committed; `src/api/types.js` names the
schemas the SPA uses (`InvoiceDto`, `CustomerPageDto`, `MailDraft`, …) and `Response<T>` (an axios
answer with a typed body). A service method says `@returns {Promise<Response<InvoiceDto>>}`, so a
renamed, removed or retyped DTO field fails `npm run typecheck` wherever the answer is used, not a
screen at run time. To refresh after a backend change:

```bash
cd backend && mvn -Pdesktop,openapi verify -DskipTests   # target/openapi.json (-Dopenapi.port=… if 18080 is taken)
cd ../frontend && npm run api:types                       # openapi-typescript → src/api/schema.d.ts
```

The `build` job of `maven.yml` does the same and fails when the committed file differs (it also
runs when only `schema.d.ts` changes). After updating `openapi-typescript` itself, regenerate the
file in the same pull request. Limits: the SaaS endpoints (`/api/me`, team, tenants) are not in the
self-host spec and keep hand-written JSDoc; endpoints that answer a `Map` (`/api/config`,
`/api/preferences`, `/api/mail/settings`, the DOCX import) are untyped in the spec, and springdoc
marks no field as required, so every field is optional (`?`). `openapi-typescript` declares a peer
dependency on TypeScript 5; `package.json` overrides it with the project's TypeScript.

## State management

There is no global store. Each view keeps its own state in `data()` and
either fetches directly on mount or after a user action. Cross-component
state is passed via `props` / `$emit` or via the router (the
`/customers/:id` route is the canonical way to open a customer detail).

This is a deliberate choice — for the size of the application, a global
store would add ceremony without solving any real problem. If you find
yourself prop-drilling three levels deep, that's a signal to either:

1. Lift the state into the parent view, or
2. Introduce a small Pinia store scoped to that feature.

Do not introduce Vuex.

## The template editor subsystem

This is the most complex part of the frontend. It's worth a dedicated
section because it has its own internal state, its own component
hierarchy, and two parallel variable registries.

### Component tree

```
TemplatesView                 /templates — list (thumbnails), create, delete
  ├─ TemplateStartModal       new template: document type + preset
  └─ TemplateEditor           the editor (also opened from DocumentModal)
      ├─ DesignPanel          collapsible "Design" tools: simple mode
      ├─ BlockOutline         "Blöcke" tools: block order, selection
      ├─ BlockLibrary         "Blöcke" tools: add blocks (disabled at their limit)
      ├─ page preview         primary workspace: preview-row × N → preview-block-wrapper (v-html)
      └─ BlockConfigPanel     settings of the selected block
           └─ VariableTextInput → VariablePicker
```

`BlockConfigPanel.vue` is generated from the block type's `fields` /
`settings` and emits a changed copy of the block; it keeps no copy of
its own. UI behaviour is documented in
[`../reference/editor.md`](../reference/editor.md).

The editor prioritizes the page preview: the tool sidebar is collapsed by
default on wide screens, while selecting a block opens its settings beside
the page. At 900px and below, Preview, tools, and selected-block settings
become separate full-width workspaces so the A4 page is not squeezed between
panels. The editor's top bar remains available for save and cancel actions.

### Dirty state and the unsaved-changes dialog

The editor is wrapped in a parent modal in two places
(`TemplatesView.vue` and `DocumentModal.vue`), so a naive backdrop click
or cancel button would discard in-progress edits silently. To prevent
this, the editor tracks a dirty state via
`src/composables/useUnsavedChangesGuard.ts`, which is created with a
getter for `this.form` and stores a JSON snapshot once the form is
fully populated. The unsaved-changes dialog itself is rendered inside
`TemplateEditor.vue` (so it inherits the editor's z-index context —
`z-index: 1100` puts it above the parent modal's `z-index: 1000`
backdrop). The dialog is purely presentational; the resolution logic
lives in the composable. Parents must forward their cancel and
backdrop-click handlers to the editor's exposed `requestClose()`
method (see [`../reference/editor.md`](../reference/editor.md#save--cancel)).

### Data model inside the editor

A template is a single `InvoiceTemplateDto` from the API. The fields
that drive the editor are `blocks` (JSON string), the margins and
`cssContent`; `htmlContent` is still generated on save (a legacy column nothing reads).

Each stored block is:

```js
{
  id: 'uuid',
  type: 'header' | 'address' | 'invoice-meta' | 'line-items' | 'totals' | 'payment' | 'notes' | 'footer',
  order: 0,                     // stored only; the editor uses the array position
  data: { ... block fields ... },
  config: { ..., format: { ... }, width: 'full' | 'half' }
}
```

`utils/template/blockModel.ts` converts between the stored form and the editor
form (`normalizeBlocks` / `serializeBlocks`) and holds the pure block
operations (create, move, duplicate, layout rows). The editor state is
`form` (array order = block order) plus `selectedBlockId`; undo/redo
(`useHistory`) and the unsaved-changes guard both watch `form`.
Drag-and-drop uses native HTML5 events in `TemplateCanvas` (`useSheetDrop.ts`) and
`BlockOutline.vue`; there is no drag-and-drop library.

### Variables

There is one variable registry, `utils/template/variableRegistry.ts` (lowercase German names:
`{{firma}}`, `{{kunde}}`, `{{rechnungsnummer}}`, `{{netto}}`, `{{iban}}` …), used by the editor,
its preview and, on the server side through the same names, the PDF. The block renderer is
`BLOCK_TYPES[i].render(data, config, ctx)` in `blockRegistry.ts`, called through
`utils/template/renderBlockPreview.js`. The former second registry (`templateVariables.js` with
uppercase `{{OWNER_*}}` names for the old HTML import) was removed together with its endpoints.

### DOCX / ODT exchange

`utils/documents/documentExchange.ts` maps between a template's blocks and the sections of an exchanged
file (`templateToSections`, `applySections`); `services/api/documentService.js` calls
`POST /api/documents/import` / `export`. Export: the "DOCX" / "ODT" buttons of a template card
(`TemplatesView`). Import: "Aus Datei übernehmen …" in `TemplateStartModal`, which applies the
file to the chosen style and opens the editor with the result; nothing is stored before the user
saves. Format and rules: [`document-pipeline.md`](./document-pipeline.md#document-conversion-docx--odt).

### Block configuration contract

A block type is described completely in `BLOCK_TYPES`
(`utils/template/blockRegistry.ts`): defaults, `fields` and `settings` (the
config panel's form), `limits` (validation and library),
`formatDefaults` and the preview `render`. The config panel
(`components/editor/BlockConfigPanel.vue`) is generated from it, so a
new option is not forgotten in the UI; `blockRegistry.spec.js` fails
when a default key has no field / setting definition.

If you add a new config key:

1. Add it to `defaultConfig` **and** `settings` in `blockRegistry.ts`.
2. Honour it in the block's `render(data, config, ctx)`.
3. Honour it in the matching `render*` method of
   `TemplateBasedPdfGenerator` (Java).
4. Add a case to `backend/src/test/resources/template-parity/cases.json`
   so both renderers are checked.

### The preview render path

The page preview, the template thumbnails and the parity test all
render a block with `renderBlockPreview(block, ctx)`: variables
resolved from the preview context (`utils/template/previewData.ts`), data
escaped with `escapeBlockData`, then `render(data, config, ctx)`. The
result is **an HTML string**, bound with `v-html`. This means:

- The render function is the security boundary. Data fields arrive
  escaped; `ctx` values (line items, labels) are escaped inside
  `render`; colors and font names from `config` are validated
  (`safeColor`, `getFormat`). Template CSS reaches the preview only
  through `scopeCss` (confined to the page, no `@import` / remote
  `url()`).
- The "no hardcoded fallbacks" rule from `AGENTS.md` means the render
  function must not invent values for missing data; the only fallback
  is the invoice-meta block's number / dates, exactly like the PDF.

### Sanitisation

There is no HTML sanitiser (the DOMPurify wrapper had no caller and was removed): the preview
never injects HTML a user wrote.

Block fields are **plain text**. The block renderers interpolate their
data into HTML strings, so `renderBlockPreview` passes the
variable-resolved data through `escapeBlockData()` (`utils/sanitize.ts`)
before calling `render()`. That
keeps user input and real customer data (live preview) from injecting
markup, and matches the backend, which escapes the same fields for the PDF.

Semgrep (`pr-sast.yml`) flags every `v-html`. A reviewed use carries a
`<!-- nosemgrep: javascript.vue.security.audit.xss.templates.avoid-v-html.avoid-v-html -- reason -->`
comment on the line above (the rule id must be the full one, including the
doubled last segment). New `v-html` must render escaped block
output or `styleElement(scopeCss(…))` CSS; HTML a user wrote must never reach it.

Errors: the shared `apiClient` (`services/platform/baseService.js`) has a response
interceptor that puts the backend's message into `error.message` (and into `data.message` for
code that reads the body), including for `responseType: 'blob'` downloads. The backend sends
`{message, code, params}`; `services/platform/apiErrors.ts` shows `errors.<code>` from the message files in
the interface language (nested messages and lists in `params` translated too) and falls back to
the German `message` for an unknown code. The codes come from the backend's `ErrorCode` /
`SaasErrorCode` (`docs/architecture/backend.md > Messages for the user`).

## Modal pattern

Dialogs follow a consistent pattern. Examples in `components/`:

- `CustomerCreateModal.vue`, `ArticleServiceCreateModal.vue`,
  `OwnerModal.vue`, `DocumentModal.vue`, `DocumentViewModal.vue`,
  `ConvertModal.vue`.

A dialog is reused rather than copied: the document form's "+" buttons for a new article or
service open the same `ArticleServiceCreateModal` as Artikel & Leistungen (with its tax rate
and note), and put the created entry straight into the document from the API's answer, since
the catalog lists only reload afterwards.

The pattern is: the parent view owns an `isOpen` ref and binds the modal
with `v-if="isOpen"`. The modal emits `close` (with no payload) and
`submit` / `save` (with the form payload). The parent closes the modal
on `close` and re-fetches its list on `save`. The modal never fetches
data on its own except for the resources it needs to populate dropdowns
(e.g. the customer list in the article/service creation modal).

**Form fields.** Every field has an `id` its `<label for>` points to, a `name` and an
`autocomplete` token (`given-name`, `family-name`, `organization`, `address-line1`,
`postal-code`, `address-level2`, `tel`, `email`, `url`; `off` for fields autofill has no token
for, such as tax id, IBAN or notes), plus `type` / `inputmode` where they fit (`tel`, `email`,
numeric keyboards), so browsers and phones can fill the owner and customer forms. Autofill knows
the street only together with the number (`address-line1`); `utils/addressFields.ts`
(`splitStreetAndNumber`, on `change` of the street) moves a trailing number into an empty house
number field. On phones every text field is 16px (`styles/base.css`), or iOS zooms in on focus.

This is intentionally simple. If a modal grows beyond a single form
(e.g. multi-step wizards), prefer a sub-component per step rather than
a state machine inside the modal.

### Document editor — `DocumentModal.vue`

**Customer selection** is `components/masterdata/CustomerPicker.vue`, a combobox (`role="combobox"` /
`listbox`, arrow keys, Enter, Escape) that searches `GET /api/customers/page?sort=name` on the
server (250 ms debounce, 20 results with a "… weitere" hint, focus shows the first 20
alphabetically). `v-model` is the customer id, `v-model:customer` the selected customer; for an
existing document it loads the customer by id to show the name. Enter never submits the form
while the list is open. Neither `InvoicesView` nor `DashboardView` loads the customer list for
the modal any more. `CustomersView` pages and searches on the server as well (50 per page,
300 ms debounce, superseded responses dropped).

The document editor modal owns a `form.items` array of trees: each
item has an optional `children: []` of sub-items. The recursive row
component `components/documents/InvoiceItemRow.vue` renders one item
plus its children, with depth-based indent. It receives the
parent array and its own index so it can splice itself out on
remove; the `+ Unterposition` button opens a small picker
(Artikel / Leistungen / Freitext) that pushes a new child into
`item.children`. The maximum visible depth is 2 (root + one level of
sub-items); the data model and the backend support deeper
nesting, but the v1 UI does not expose it.

**Lines come and go through `utils/documents/formItems.ts`**: `itemFromApi` / `itemToApi` (the
API shape, including `unbilledItemId`), `catalogLine` (a catalog entry), `lineFromEarlier` (a line
of the customer's earlier documents, `EarlierItemsModal.vue`, `GET /api/customers/{id}/items`) and
`lineFromUnbilled` (a row of unbilled work, `UnbilledItemsModal.vue`, shown for invoice types
only; the line keeps the row's id, and saving the document bills it). The buttons and dialogs of
these sources, plus "Paket einfügen" (`PackagePickerModal.vue`, a service package, #143, turned
into lines by `utils/documents/packageLines.ts`), live in `DocumentLineSources.vue`, which hands
the form finished lines. Quantity and price are
`AmountInput.vue`: a plain number is taken at once, a calculation (`3,5 × 4,2`, `+ - * / ×`,
brackets; `utils/documents/amountExpression.ts`, decimal arithmetic on text, rounded half-up to
4 / 2 places) on Enter or blur; an invalid one marks the field and keeps the old value. The modal
provides two lookups the rows inject: `LAST_PRICES` (`composables/useLastPrices.ts`, the newest
price per catalog item for the chosen customer, shown by `LastPriceHint.vue` with a button that
takes it) and `COMPANIONS` (`composables/useCompanions.ts`, `GET /api/catalog/companions`: what
usually comes along on the invoices; `suggestionsForItem` adds those after the fixed links of the
catalog, with "meist dabei: auf 4 von 6 Rechnungen"). Both ask again only when the set of
catalog items or the customer changes and drop a late answer.

**Local recovery of document forms (#145).** `composables/useDocumentDraft.ts` writes an allowlisted
snapshot to browser `localStorage` after 700 ms without form changes. The key is one document id, or
one new-document type; in SaaS it also includes the signed-in user and active tenant. The snapshot
keeps editable dates, customer, notes, tax/layout choices and line trees, never a document number,
status, payment date or sign-in token. Storage reads, writes and removals are best-effort: blocked or
full browser storage does not prevent editing or saving. On reopening, a localized prompt shows the
saved time; **Wiederherstellen** applies the snapshot, **Verwerfen** removes it, while Escape or
clicking outside leaves it available. If another editor replaced the snapshot while the prompt was
open, the answer is not applied and the prompt asks again about the newer one. A successful API save
clears its slot only while the slot still holds the submitted values; a late response updates the list
without clearing a newer draft or closing a form with newer edits. Such a form moves on to the saved
draft (`composables/useSaveTarget.ts`): the next save updates the document the create or revise call
returned, and the newer edits move to that document's slot. A save during a running save waits for it,
so it never creates a second document. New data for the same document id does not reset an open form.
Closing the form flushes a pending debounce so recovery still works after
an accidental close. There is no server-side copy.
The desktop window uses the same-origin backend (`http://127.0.0.1:8080`) and the stable Tauri
identifier `de.billery.desktop`; the profile is therefore expected to remain associated with the
installed app across updates. An actual installer-to-installer update is not covered by the frontend
test suite and needs a release smoke test.

The customer card shows `components/masterdata/UnbilledWorkPanel.vue` (offene Posten): running
timers with their stop button, the open rows a page at a time, and `UnbilledItemForm.vue` to
note or change a row (free, or from the catalog). Service: `services/api/unbilledService.ts`.

The view modal `DocumentViewModal.vue` flattens the tree into a
position-numbered list at render time (`flatItems` computed) and
shows child rows with the same indented/grey description style as
the PDF.

### Action bar of the view modal

`useDocumentDetails` watches the visible document ID once. Closing or switching
documents invalidates pending reads and resets the forms, even when reopening
the same ID. The payment form keeps its original invoice ID. PDF and XRechnung
downloads keep the ID and file name from the click that started the request.

Everything a user can do with an open document sits in one bar at the
bottom of `DocumentViewModal.vue` (`.modal-footer`, sticky, so it stays
visible while a long document scrolls). The header only shows the title,
the status badge stays in the details. The bar has three groups in two
rows:

| Group | Content | Source |
|-------|---------|--------|
| top row, the lifecycle strip (`.action-group-lifecycle`) | a caption and the next lifecycle step; the first button is the **only** `.btn-primary`, further status changes are secondary | `lifecycleActions`, `lifecycleCaption` |
| row below, left (`.action-group-document`) | PDF, E-Rechnung (issued invoices, credit notes), Per E-Mail (only for writing roles in SaaS), Duplizieren, Bearbeiten, Wiederherstellen | template |
| row below, right (`.action-group-end`) | "Mehr" menu, Schließen | `menuActions` |

- **Per E-Mail** opens `SendMailModal` (nested above the view, `--z-modal-nested`): sender
  account (the default first), recipients (split at comma, semicolon or space, at most 5 with CC),
  subject and text from the company's template (editable), the PDF as attachment, optionally the
  XRechnung (disabled with the missing fields named), "Kopie an mich". An invoice draft shows
  "Ausstellen und senden" and is issued only after a `confirm()`. Without a mail account the
  dialog links to Einstellungen → E-Mail-Versand → Absenderkonten (SaaS bookkeepers are told to ask an
  administrator). After sending, the view reloads the document (issued, or an offer now
  "Gesendet"), says where it went and emits `status-updated`; the history shows "Per E-Mail
  gesendet". Services: `services/api/mailService.js`.

- **Two kinds of buttons, kept apart:** the strip changes the document's
  status, the row below works with the document as it is. Side by side
  in one row, "Angenommen" read like one more option next to "PDF". The
  strip therefore has a row, a tint (`--color-primary-soft`, border
  `--color-primary-border`) and a caption of its own; the caption also
  names the group for screen readers (`aria-labelledby`). The caption
  follows the `kind` of the actions: `'status'` buttons are named after
  the status they set and get "Status setzen auf:" (offers and cost
  calculations: "Gesendet", "Angenommen", "Abgelehnt"); `'step'` buttons
  are named after what they do and get "Nächster Schritt:" ("Ausstellen",
  "Zahlung erfassen", "In Rechnung", "In Angebot"). Without a next step
  there is no strip and the bar is one row. A new lifecycle action goes
  into `lifecycleActions` with its `kind`, never into the document row.

- **Next step:** invoice draft → "Ausstellen"; open invoice → "Zahlung
  erfassen"; offers and cost calculations → the statuses
  `OFFER_TRANSITIONS` allows, without `CANCELLED`, plus "In Rechnung" /
  "In Angebot" when the parent list allows converting
  (`listActions.convertToInvoice` / `convertToOffer`). When there is no
  next step (paid, cancelled, converted, credit note) the PDF download is
  the primary button, so the bar always has exactly one.
- **"Mehr" menu:** the rare and destructive actions, each with a
  confirmation: "Stornieren" (invoice: creates the credit note; offer /
  cost calculation: the final status `CANCELLED`), "Archivieren", and
  "Löschen" (emits `delete-request`; the list asks and deletes). The
  button is absent when the menu would be empty. It is a menu button
  (`aria-haspopup="menu"`, `aria-expanded`, `role="menu"` /
  `role="menuitem"`): it opens upward, focuses the first entry, the arrow
  keys, Home and End move, Escape closes it with the focus back on the
  button, a click outside closes it. The menu itself is the shared
  `components/ui/ActionMenu.vue`; the view only lists `menuActions`.
- **History:** `DocumentHistory.vue` lists the entries (date, action, details,
  in SaaS the user); an action's label comes from `view.historyActions.<ACTION>`
  if the message files have it, otherwise "Sonstige Änderung", so a new action
  (such as `IMPORTED`, #76) needs only its texts. Older status entries holding
  `Status <id>` show the status name.
- **Payments:** the table is `DocumentPayments.vue` (shows, strikes through
  reversals, emits `reverse`); the view asks and reverses. "Bezahlt" with one
  click lives outside the view: `QuickPayButton.vue` (shown only for an
  issued, open, active invoice) in every row of the document list and in the
  dashboard's `OverdueInvoices.vue` (the overdue invoices of any period, first
  five, hidden while none; on a phone only number, open amount and button). It
  records the open amount dated today in the user's time zone
  (`utils/dates.ts`, never `toISOString()`'s UTC day) and offers "Rückgängig"
  in a toast. A row can disappear after the payment (the overdue card, a list
  filtered by "Offen"), and Vue drops events of an unmounted component, so the
  button also counts `utils/documents/paymentEvents.ts`; such views watch that counter.
- **Payment reminders and dunning letters (#70):** `DunningSection.vue` in
  the view of an issued invoice lists its dunnings (stage, date, deadline,
  open amount, fee, total, sent or not) with "PDF" and "Per E-Mail" (the
  ordinary `SendMailModal` with the dunning's own id). While the invoice is
  overdue (`isInvoiceOverdue`) and stage 2 is not reached, "Mahnung erstellen"
  opens `CreateDunningModal.vue`: only stages above the highest are offered,
  fee, deadline and letter text are prefilled from Einstellungen → Dokumentvorlagen → Mahnungen
  (`DunningSettings.vue`, `services/api/dunningService.ts`) and refilled per
  stage, and a notice says the dunning is frozen at once. A created dunning
  goes straight on to the mail dialog; nothing is sent without a click. The
  list rows (`DocumentStatusCell.vue`: status, `DunningBadge.vue`,
  `QuickPayButton`) and the dashboard's `OverdueInvoices.vue` show the stage
  an invoice reached (`InvoiceDto.dunning`); the filter `dunningDue`
  (`isDunningDue` in `utils/documents/documentStatus.ts`, the server's
  `InvoiceListQuery.DUNNING_DUE`) lists the invoices due for their next
  stage, linked from the overdue card. Dunnings never appear as rows of their
  own. The history labels (`utils/documents/documentHistory.ts`) know
  `DUNNING_CREATED` / `DUNNING_SENT`.
- **Forms replace the bar:** "Zahlung erfassen" and "Duplizieren" show
  their form in the footer instead of the bar (`showPaymentForm` /
  `showCloneForm`, both cleared by `resetFooter`) and focus
  its first field; "Abbrechen" brings the bar back. A refused action
  shows its message above the bar (`.action-error`, `role="alert"`).
- **Which actions the list offers** (edit, archive, restore, delete,
  convert) still comes from the parent through the `listActions` prop;
  the dashboard and the customer view pass fewer, so the bar is shorter
  there.
- **Phones (≤ 600 px):** the strip's caption stands above its buttons,
  which share the width; the other buttons share the rows below.

A new action goes into `lifecycleActions` (a step of the document's
life, with its `kind`), the template's document group (something done with the document)
or `menuActions` (rare or destructive, with a confirmation), never
back into the header. `DocumentViewModal.spec.js` asserts the bar per
document type and status; the smoke suite opens a draft and checks the
primary button, the captioned strip and the menu.

### `item_type` is a domain discriminator, not a UI preference

Root rows are always `ARTICLE` or `SERVICE` — there is no
"Freitext" tab at the document level. Pricing is only meaningful
when the row references a catalog entry, so the editor restricts
the top-level picker to the catalog tabs.

A `CUSTOM` row is a free-text note and may only appear as a
sub-item. `InvoiceItemRow.vue` detects this via the `isNote`
computed and hides the qty / unit / unit-price / total columns,
swaps the `Beschreibung` input for a multi-line `<textarea>`, and
tints the row with an amber left border. The same row shape
flows through the API; the backend normalises any pricing fields
on a `CUSTOM` row to neutral values (`quantity=1`, `unit_price=0`,
`total_price=0`, `unit=""`) at both the service and repository
layers so the invariant cannot be bypassed by a malformed DTO.

## Composables and static data

- `composables/useDocumentType.js` — encapsulates the
  document-type → label / strategy mapping. Use this from any view that
  needs to display document-type names in the UI.
- `data/documentTypes.ts` — static lookup table for dropdowns. The
  values here must match the IDs in `V1__baseline.sql` (`document_type` and
  `document_status` rows). The template start gallery's presets live in
  `utils/template/templatePresets.js` (built from the block registry).

## Design system

Files in `frontend/src/styles/`, imported once in `main.js`:

| File | Content |
|------|---------|
| `tokens.css` | `:root` custom properties. Palette (`--blue-600`, `--gray-500` …) and **roles** (below). Spacing `--space-1…8` (4 px steps), radii `--radius-sm/md/lg/xl`, type `--font-size-xs…2xl` / `--font-weight-*`, shadows, stacking `--z-modal` (1000) and `--z-modal-nested` (1100, the template editor's unsaved-changes dialog over a modal). |
| `base.css` | Box-sizing and margin reset, page font, one `:focus-visible` ring. |
| `components.css` | The shared classes listed in the conventions. |

Roles: `--color-primary` (+ `-hover`, `-active`, `-soft`, `-border`) for the main action and
selection; `--color-danger`, `--color-success`, `--color-warning` (+ `-soft` backgrounds) for status
and destructive actions; `--color-text` / `-strong` / `-muted` / `-subtle`; `--color-border` /
`-strong`; `--color-surface` / `-subtle` / `-muted`; `--color-nav`. A theme (dark mode, a white-label
tenant) replaces the roles, not the components.

**The guard:** `styles/colorLiterals.spec.js` fails when a `.vue` file has a hex / `rgb()` / `hsl()` literal in
its style blocks, or any stylesheet under `src/` but `tokens.css` has one (read from disk: Vitest hands
CSS to `?raw` imports empty), so CSS moved out of a component (`<style scoped src="./X.css">`) stays
checked. The migration is finished, so `colorLiterals.baseline.json` is empty (`{}`); the
mechanism stays as a per-file allowance (`UPDATE_COLOR_BASELINE=1 npm run test:run -- colorLiterals`
rewrites it, and the spec fails if a file is *below* its baseline until it is lowered). Use a role or add
one to `tokens.css`. The document preview of the template editor is exempt (`TemplateThumbnail.vue`,
`blockRegistry.ts`, `previewData.ts`): its colours come from the template and mirror the PDF (renderer
parity); the sheet of the editor preview uses `--color-paper`, which stays white in every theme.

**File sizes (#84):** `src/fileSizes.spec.js` allows a source file (`.vue` as a whole, `.js`, `.ts`;
specs, `.d.ts` and `src/test/` excepted) at most 300 counted lines; blank and comment lines do not
count. The larger files when the rule came in are in `src/fileSizes.baseline.json` and may only shrink
(the spec fails below an entry until it is lowered: `UPDATE_FILE_SIZE_BASELINE=1 npm run test:run --
fileSizes`). Cut along responsibilities: state and browser logic into a composable, pure data or
calculations into `utils/<topic>/`, a section into a presentational subcomponent (props in, events out);
public props / emits stay. The backend has the same rule (`FileSizeTest`).

**Migration status:** every view and dialog is migrated: no colour literals, no own `.btn-*`,
table or modal-shell copies in any component. The status pills `.status`, `.card`, `.btn-outline` and the
modal shell are shared. Vitest does not process CSS, so check the result with `npm run build` and a look at
the screen, and check a removed rule did not leave part of a grouped selector behind.

**Writing a view or dialog:** use roles (`var(--color-…)`) instead of literals, the shared classes instead
of your own `.btn-*` / table / badge copies, and put `btn` next to the variant class
(`class="btn btn-primary"`). Two to four exclusive choices are a `.segmented` group
(`role="radiogroup"`, buttons with `role="radio"` and `aria-checked`), e.g. "Person | Firma" in the
customer form (#119) and the text size in the design panel. A scoped rule in the component wins over the global class, so only add
what is specific to the view (layout). A full-screen modal on phones sets `padding: 0` on its backdrop.

## Conventions (frontend-specific)

- **TypeScript (#39).** Write new modules in `.ts` and new components with
  `<script setup lang="ts">`. Keep the extension in imports. Existing Options API
  components move to TypeScript in stages.
- **Design system:** colours, spacing, radii, type, shadows and
  z-index layers are CSS custom properties in `styles/tokens.css`; a
  component writes `var(--color-primary)`, not `#2563eb`. Components
  use the roles (`--color-*`), never the palette (`--gray-500`)
  directly. Shared classes (`.btn` with `.btn-primary` /
  `.btn-secondary` / `.btn-danger` / `.btn-success`, `.form-control`,
  `.data-table`, `.badge-*`, `.card`, `.status`, `.modal-backdrop` / `.modal-panel` with `-sm` / `-lg`) live in
  `styles/components.css`; a view adds only its own layout. For a boxed form message,
  pair `.form-notice` with `.notice-error`, `.notice-warning` or `.notice-success`.
  Keep extra spacing in the component. Inside a
  `.modal-panel` the `.form-group` and `.form-actions` are styled by the
  panel, so a modal only needs the markup; compact modal forms add
  `.form-actions-compact` for `gap` and `margin-top` of `var(--space-2)`.
  Mail and dunning forms use `.mail-dunning-form` in settings and dialogs.
  Its field rules follow the equally specific panel rules to preserve the
  compact spacing and label styles. A full-screen modal on phones
  (`DocumentModal`, `DocumentViewModal`) sets `padding: 0` on its backdrop in
  its own 600 px rule, because the shared rule leaves 8 px around a panel. See
  [Design system](#design-system) below.
- **Other CSS is per-component `<style>` blocks** (some `<style scoped>`,
  others global); `App.vue` defines the navbar. There is no CSS
  preprocessor.
- **ESLint** runs through `npm run lint`. Follow the surrounding formatting
  and give a reason for each suppression.
- **The editor render path is the security boundary** for any
  user-supplied content. New `v-html` bindings may only show content
  generated by `renderBlockPreview` (escaped block data) or template CSS
  passed through `scopeCss` and `styleElement`.

## Testing

- Vitest ^5.0.5 with the `jsdom` environment. See `vitest.config.js`.
- Spec files live next to the source as `Foo.spec.js` or `Foo.spec.ts`.
- Test surfaces: `utils/**`, `services/**`, `composables/*`, `components/**` (the plugin diagnostics
  spec is under `src/utils/` to match the Vitest include glob;
  `npm run test:run` prints the current numbers). New
  components should ship with at least one spec covering the render or
  interaction that was the reason for the change.
- `npm run test:run` for a single run, `npm run test` for watch mode,
  `npm run test:coverage` for V8 coverage.
- `npm run lint` and `npm run typecheck` run in the same CI job (`frontend-test`) before the tests.

## Build and dev

- `npm run dev` — Vite dev server on `:5173`, HMR enabled. The `/api`
  path proxies to `http://localhost:8080`; the API base URL is configured by
  `VITE_API_BASE_URL`. Use `npm run dev -- --host 0.0.0.0` to make the dev
  server reachable from a phone on the same network.
- `npm run build` — production build into `dist/`. The output is plain
  static files. Drop them into `backend/src/main/resources/static/`
  and the Spring Boot app will serve them (see `SpaWebConfig` in
  [`backend.md`](./backend.md)).
- `npm run preview` — local preview of the production build.

## Implementation notes

- **Read-only companies (#174).** The membership selected by `activeTenantId` supplies the status
  from `GET /api/me`. For CLOSED and SUSPENDED, App shows a persistent notice and
  `tenantWritable()` blocks editing independently of role permissions. Members can still read,
  download, send feedback and leave under the existing rules. The server checks each request.

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **Service packages (#143).** A package is a catalog entry for a whole job. The Pakete section
  of the catalog (`ServicePackagesPanel.vue`) pages and searches on the server
  (`GET /api/service-packages?q&page`) and shows each package's line count and net at current
  prices (`packageNet`, exact in cents). `ServicePackageModal.vue` edits a package through
  `utils/documents/packageForm.ts` (one select over services and articles per line,
  `article:<id>` / `service:<id>`, or `custom` for a note below a line; an empty price means the
  catalog price at insertion) with `PackageLineFields.vue` as the row, which changes the line in
  place through `setLineField` like the document rows. In the editor, `packageLines` turns a
  package into ordinary lines: the package's quantity, its own price or else the catalog price
  the API sends with the line, the catalog's name, description, unit and VAT rate, notes as the
  heading of a `custom` sub-line with their parent's rate. **Nothing on the lines refers to the
  package**, so changing or deleting it never touches a document. Search shows packages in the
  quick search and on `/search`, both opening `/articles-services?package=<id>`.
  **#79 stays as it is:** the fixed service → article link ("Dazu passend") is a one-line
  suggestion while writing, a package is a deliberate multi-line insert; the two do not replace
  each other, and inserted package lines get the usual suggestions. The "usually billed too"
  reminder (#139) does not suggest packages yet.
- **Text snippets (#144).** `SnippetSettings.vue` and `SnippetPicker.vue` share
  `SnippetList.vue`. The picker loads one page on opening and passes its location
  to `GET /api/snippets`. `DocumentModal` supplies live form values to nested
  rows through `SNIPPET_TEXT`. `snippetText.ts` reuses the template variable
  builders without sample data. The field receives a plain replacement through
  `setRangeText` and its normal input handler. `VariableTextInput` in the mail
  dialog inserts a fragment of text and chips at the saved selection.
  See [text snippets](../reference/variables.md#text-snippets).
- **Dashboard periods.** The last twelve months start on the first day of the
  month eleven months ago and end today. Custom dates stay local calendar
  days. Invalid ranges clear the previous results and suspend period queries.
  The dashboard and document list share `DocumentPager`. Paging the dashboard
  preserves its period, invoice types, status and inclusion of archived records.
  The separate overdue card links to the document list with `year=all` for
  both overdue and dunning filters. Opening the list directly still defaults
  to the current year.

- **Job costing (#77).** `PostCalculationPanel` in the document view and
  `PostCalculationList` on the dashboard share `PostCalculationDetail`. Each
  loads only when expanded. Changing the dashboard period resets the page and
  cancels outstanding requests. The server calculates the [net comparison](../reference/document-types.md#job-costing).

- **Search (#39).** `composables/useSearch.ts` calls `GET /api/search` after a pause in typing.
  The search page (`SearchView.vue`) waits 300 ms for at least one character. The global
  shortcut opens `SpotlightSearch.vue`, which waits 150 ms for at least two characters.
  Changing or clearing the query cancels the timer and invalidates outstanding responses.
  `utils/searchResults.ts` builds the document links for both views. The offer validity
  date comes from `SearchInvoice.dueDate`, as in the document list. Spotlight shows up to
  five hits per group and uses those same hits for arrow keys, Enter and clicks.

- **Introductory tour and demo (#14).** `utils/tour/tour.js` (driver.js) leads through five stations, each opening its page by route (`?tab=` / `?type=`) and pointing at a `data-tour` element; keep those attributes when a view changes (`e2e/tour.spec.js` walks all stations). It starts by itself in the demo (`BILLERY_DEMO=true`, every browser session), in self-host / desktop once per installation and only without documents (`TourController`, `@Profile("!saas")`, `GET`/`PUT /api/tour`, `user_settings`), in SaaS once per user (`tourSeen` of `/api/preferences`, `app_user.tour_seen`, saas `V12`). Every way out of a tour goes through `startTour`'s `stop()`: driver.js reports `onDestroyed` only after a station's animation, so a quick skip went unrecorded. Einstellungen → App & Hilfe → Hilfe starts it again. **Interactive first steps (#78):** `utils/tour/guidedTour.ts` + `GuidedTourBar.vue`; its cleanup (`POST /api/tour/cleanup`) deletes only records the walkthrough created (`X-Billery-Tour` header on its POSTs, `tour/TourRecords`), never an id it is merely sent. There is also a second tour through templates and editor (`runTemplateTour`, also "Kurz erklärt" on `/templates`; it opens and closes the editor itself, and its logo station opens the tools drawer at the logo box). `DemoMode.refuse` blocks mail accounts, test mails and mail to customers in the demo. **Demo feedback (#60):** only with `BILLERY_DEMO=true` and `BILLERY_DEMO_FEEDBACK_NTFY`: `DemoFeedback.vue` (floating at the bottom right, in the header on a phone, hidden while the tour runs) posts to `POST /api/demo/feedback`, which forwards to ntfy at once (nothing stored: the demo has no mail and is reset nightly) under in-memory limits (5/h and 20/day per address, 30/h in total, every attempt counted, 2 000 characters, the body read by the controller itself and refused above 16 KiB before parsing, honeypot field); `GET` says `enabled`, `POST` is 404 outside the demo. **First start** (`utils/tour/firstRun.ts`, run by `App.vue`): while no language is stored `WelcomeLanguageDialog` asks for it (preselected from the browser), then the tour starts by its rules, and after it (`onFinished` of `runTour`, also after the templates tour it led to) `OwnerModal` offers the company data with "Später" when there is no owner; not in the demo, only for managers in SaaS. `e2e/global-setup.js` marks the tour as seen and stores German as the language so neither covers the screens of the other specs; `e2e/first-start.spec.js` tests the first start with `page.route` answers of a fresh installation. Details: `docs/architecture/frontend.md`, operating a demo: `docs/operations/demo.md`.

- **SaaS feedback (#60).** In Einstellungen → App & Hilfe → Hilfe, `HelpSettings` mounts `SaasFeedback.vue`
  only in SaaS. For every role with a ready SaaS session, `App.vue` also mounts the form
  in `FeedbackBadge.vue`, keyed by active company so drafts and consent cannot follow a switch.
  The demo shares the badge placement, tour visibility and focus handling. Escape keeps the draft
  and returns focus to the toggle. The server still labels messages with the fixed path
  `/settings/help` regardless of the current page. `saasFeedbackService.ts` uses the authenticated client for `GET` and `POST`
  on `/api/feedback`. The form stays hidden unless enabled for the active company. The checkbox
  authorises sharing the verified email for one message and clears after success. The request
  never contains the address or a browser URL. See [delivery and limits](./multi-tenancy.md#implementation-notes).

- **Interface languages (#15).** German (default and fallback) and English, user interface only: PDFs, mail templates and XRechnung stay German, template variable names stay German ids. `src/i18n/index.js` (vue-i18n, Composition mode with `$t` injected; `t()` and `applyLanguage()` for code outside components), messages in `src/locales/de.json` / `en.json`. Numbers and dates in the interface go through `utils/format.ts` (interface language, `0` is a value), never a local `Intl.NumberFormat('de-DE')`; notices go through `showToast` and questions through `await askConfirm(...)` (`composables/useToast.ts` / `useConfirm.ts`), never `alert()` / `confirm()` (none is left). **A new UI text goes into both files**, never into the markup: `locales.spec.js` fails on different key sets, an empty message, a key the code uses but the files lack or a message that does not compile (`@` and `{` are syntax: `{'@'}`); ESLint `@intlify/vue-i18n/no-missing-keys` checks every file and `no-raw-text` every `.vue` template (attributes and script texts by review). **Block registry:** its German editor texts stay in `blockRegistry.ts` as the DOCX / ODT exchange words (`exchangeName` / `exchangeLabel`), the displayed ones are getters over `blocks.*`, and `de.json` must match the source (`blockRegistry.spec.js`); a new field label goes into the registry **and** both message files. The language is stored by `GET`/`PUT /api/preferences` (`PreferencesController`, interface `preferences.UserPreferences`: `InstallationPreferences` = `user_settings` `ui_language` for self-host / desktop, SaaS `AccountPreferences` = `app_user.ui_language`, `V11__user_language.sql`, per user and without `X-Tenant-Id`; the same endpoint carries the SaaS tour state `tourSeen`, `V12__user_tour_seen.sql`) and applied in `main.js` before mounting (`loadLanguage`, German when unreadable); Einstellungen → App & Hilfe → Sprache (`LanguageSettings.vue`) changes it. Settings area titles and the tours read their texts through getters, so they follow the language at once. Tests mount with i18n through `src/test/setup.js`. A further language is drafted with `node scripts/translate-locale.mjs <code>` (DeepL; key from `DEEPL_API_KEY` or `~/.config/billery/deepl.key`, never in the repository or CI; glossary `scripts/i18n-glossary/`; `translateLocale.spec.js` checks that every message survives the syntax protection) and reviewed by a speaker before it goes into `LANGUAGES`; `en.json` stays hand-written.

- **Updates (#54).** Self-host and desktop (`@Profile("!saas")`): `update/UpdateCheck` asks
  `api.github.com/repos/billery-app/billery/releases/latest` at most every 12 h (a failure retried after 1 h;
  never more than one request a minute, whatever "Jetzt prüfen" or the switch ask: the endpoint
  has no login in self-host), accepts only a version tag and a `https://github.com/`
  page, and compares with `AppVersion` (`update/Versions`, semantic order, a release after its
  pre-release). Off for `BILLERY_UPDATE_CHECK=false`, the demo and a `dev` build (`configurable:
  false`, `PUT` answers 409); users switch it in Einstellungen → App & Hilfe → Updates (`user_settings`
  `update_check`). `GET`/`PUT /api/updates` (`UpdateController`), SPA: `UpdateSettings.vue`
  (desktop: backup first, then `installUpdate`; self-host: link to `docs/operations/updating.md`)
  and `UpdateBanner.vue` (dismissed per version in `localStorage`). The request is an outbound
  connection: a change to what it sends goes into `updating.md` and the env-var docs.

- **Number schemes (#82).** Einstellungen → Dokumentvorlagen → Nummernkreise (`NumberSchemeSettings.vue`, `/api/settings/number-schemes`, `numbering/NumberSchemeService`): per type the prefix (`prefix_*` in `user_settings`), the structure (`number_pattern_*`, `numbering/NumberPattern`: free text with `{präfix}`, `{jahr}`, `{jahr2}`, `{monat}` and exactly one `{nr}` / `{nr:N}`, no `/`), the counter (`number_yearly_*`: per year, or for good under `doc_year = 0` of `document_number_series`) and the next counter (only raised). The SPA previews the next number with `utils/documents/numberPattern.ts`; it and the Java pattern are checked against the same `number-pattern/cases.json`. The service refuses an invalid or shared prefix, an invalid or shared structure, a yearly counter without the year, a lower next counter and a structure that would repeat a number a document carries; `DocumentNumberService.reserve` additionally skips a number that is taken anyway, so no number is ever given twice. Handing out a number and changing a scheme both take the numbering lock first (`UserSettingsRepository.lockNumbering`); keep that call in any new numbering path. The document lists sort by `invoice.number_year` / `number_sequence`, recorded when a number is given (on commit), not by the number's text.

- **Settings page.** Keep the [task groups](#settings-overview), paths and translated area names
  in `frontend/src/utils/settingsAreas.js` aligned with the documentation. `visibleGroups()`,
  group routes and `guardSettingsArea` share each area's `available()` rule. Register a new sub-page's id in the
  router and its component in `SettingsAreaView`. Only add an area when its destination exists.

**Lint and type check (#39).** TypeScript checks everything (`tsconfig.json`, `vue-tsc`): the `.ts` files, and through `checkJs` the JavaScript and components, where JSDoc types count, so a wrong `@param` / `@returns` is an error. **The core modules are TypeScript** (`utils/template/blockRegistry.ts`, `blockModel.ts`, `blockValidation.ts`, `documentExchange.ts`, `previewData.ts`, `invoiceVariables.ts`, `variableRegistry.ts`, `documentStatus.ts`, `vat.ts`, `data/documentTypes.ts`); a new module is written in TypeScript, imports carry the `.ts` extension. Of `strict`, `noImplicitThis`, `strictBindCallApply`, `strictFunctionTypes` and `alwaysStrict` are on; `strictNullChecks`, `noImplicitAny` and type-checking the `*.spec.js` files (their errors come from `wrapper.vm` on Options API components) come with the later steps of #39. Shared JSDoc types live in `src/types.js` (`PropType` casts for array props), `utils/dom.ts` types `$event.target` for templates (`inputValue($event)`), `utils/route.ts` reads `$route.query` / `params` (`param`, `numberParam`). ESLint uses the recommended rules plus `eslint-plugin-vue`'s `flat/recommended` without its layout rules (there is no formatter, no Prettier), and typescript-eslint's recommended rules for `.ts` files. A suppression always carries its reason (`-- …`). `frontend.yml` runs lint, type check, `npm run test:run` and `npm run build`.

**Document rows (#39, #84).** `InvoiceItemRow.vue` owns recursive editing and key generation.
`InvoiceItemSuggestions.vue` displays linked entries and emits the chosen suggestion or dismissal key.
`InvoiceItemPicker.vue` stays mounted when hidden so free text preserves both catalog selections.
Closing explicitly or adding a catalog entry clears both previews and selections but keeps the tab.
Each component owns its scoped styles, including the picker’s mobile rules. Continue #39 separately
for DocumentModal, DocumentViewModal and DashboardView.

**Document list (#39, #84).** `InvoicesView.vue` uses the Options API with `defineComponent` and
keeps routing, filters, debouncing, paging, stale response handling and dialogs. `InvoiceToolbar.vue`
renders the type and archive selectors and filter controls. `InvoiceTable.vue` renders the columns,
row states and tour markers and emits the same open event for mouse and keyboard activation.
Both components own their scoped styles. All three files are checked in strict mode.

**Customer detail (#39, #84).** Both `CustomerDetailView.vue` and `CustomerStatistics.vue` run under
the strict TypeScript check. The view keeps route changes, paged tabs and document dialogs together.
The statistics component renders the server summary independently of loaded pages and owns its scoped styles.

**Strict service checks (#39).** All 15 JavaScript API services plus platform updates and preferences
participate in the strict pass. Keep both the configuration entry and the file directive. The
transport tests in `legacyServices.spec.ts` check requests, response wrappers, file transfers and errors.
`serviceContract.spec.ts` compiles positive and negative calls and renames DTO fields in memory.
Run both with `npm run test:run -- legacyServices serviceContract` alongside `npm run typecheck`.

The desktop contract lacks SaaS team operations. Update state, preferences, licenses, feedback,
logo upload, document import, price adjustment results and mail settings use maps or incomplete
response descriptions. Keep explicit local shapes for those fields, using generated nested types
where available. Backup writes return the status or file DTO despite wildcard responses. The
`Nullable` alias in `src/api/types.js` covers explicit nulls such as unchanged passwords, a default
template source and a missing conversion due date. File transfers still use FormData and Blob.
In a separate contract change, expose named DTOs, multipart and binary media types, required and
nullable properties, and a SaaS specification. Regenerate the contract, replace each local shape
with its generated counterpart and repeat the negative type checks and transport tests.

**Typed API (#39, step 2).** `src/api/schema.d.ts` is generated from the backend's OpenAPI spec (`mvn -Pdesktop,openapi verify -DskipTests`, then `npm run api:types`) and committed; `src/api/types.js` names the schemas, and the services type their parameters and answers with them (`Promise<Response<InvoiceDto>>`). **A DTO change in the backend needs a regenerated `schema.d.ts` in the same pull request:** the `build` job of `maven.yml` regenerates it and fails on a difference. SaaS-only endpoints are not in the spec and keep hand-written JSDoc. Details: `docs/architecture/frontend.md > Typed API`.

**Next:** [`data-model.md`](./data-model.md) — entities, schema,
relationships, migration policy.
