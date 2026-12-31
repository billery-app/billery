# Template System

> **Status:** chapter 5 of the `docs/architecture/` series.
> **Audience:** contributors and maintainers.
> **Scope:** the block-based template engine, the variable registries, the
> render path, and the contract that keeps the editor, the renderer, and
> the database in sync. This is the most distinctive part of the system
> and the one most likely to be extended.
> For the higher-level system view see [`overview.md`](./overview.md). For
> the PDF / XRechnung / mail output see
> [`document-pipeline.md`](./document-pipeline.md). For "how do I add
> a block" see [`../guides/extending.md`](../guides/extending.md).

## One template system

A template is its **blocks** (`invoice_template.blocks`, JSON): the editor (`TemplateEditor.vue`),
the preview and the PDF (`TemplateBasedPdfGenerator`) all work from them, with the lowercase
German variables of `utils/template/variableRegistry.ts`. **The PDF renderer does not fall back to HTML**:
`InvoiceTemplateRepository.findForDocument` looks for a template with valid blocks and
returns null if there is none. The generator then throws `MissingConfigurationException`.
A template row without blocks (stored by the former DOCX/ODT import) gets the default
layout from `TemplateBlocksBackfill` at the next startup.

The older HTML representation (`html_content`, `css_content`) is gone as a path: `html_content`
is still written by the editor and read by nothing, `css_content` is the template's own CSS of
the block path. The DOCX/ODT exchange works from the blocks too
([`document-pipeline.md`](./document-pipeline.md#document-conversion-docx--odt)).

## Block-based system: end to end

### Storage

`invoice_template.blocks` is a JSON-serialised array of block objects:

```js
[
  {
    "id": "uuid",
    "type": "header",        // or address, invoice-meta, line-items, totals, payment, footer
    "order": 0,
    "data":   { ... },       // block-specific
    "config": { ... }        // block-specific
  },
  ...
]
```

`V1__baseline.sql` seeds the database with **four** default templates
(`Standardrechnung`, `Standardangebot`, `Standardkostenberechnung`,
`Standardteilrechnung` — document type ids 1, 2, 3, 4); `V7__dunning.sql`
adds `Standardmahnung` for dunning letters (type 7, #70: no lines or
totals, title `{{mahnstufe}}`, the letter in a notes block). The
`FINAL_INVOICE` type (id 5) has no seed template. Each
row carries a hand-written block JSON; the block JSON is identical in
shape across the four rows — this is the seed format the editor
understands.

### Authoring

`TemplateEditor.vue` is the only authoring tool (UI details in
[`../reference/editor.md`](../reference/editor.md)):

1. Open `/templates` → `TemplatesView` lists the templates with
   thumbnails.
2. "Neue Vorlage" → `TemplateStartModal` (document type + preset) →
   the editor opens with a complete, valid template; or edit an
   existing one.
3. Simple mode ("Design") changes the look of the whole document;
   advanced mode ("Blöcke") adds, orders and configures single blocks.
4. Save → `POST /api/templates` / `PUT /api/templates/{id}` with the
   whole `InvoiceTemplateDto`. Saving is refused while a required block
   is missing or a block exceeds its limit.

The block JSON is the editor's source of truth. `css_content` is edited
under "Für Fortgeschrittene: eigenes CSS"; `html_content` is still generated
from the blocks (placeholders kept) but read by nothing.

### Block model and registry (frontend)

- `utils/template/blockModel.ts` — array order is the block order while
  editing; `normalizeBlocks` (load: sort by stored `order`, migrate
  legacy data) / `serializeBlocks` (save: `order` = index),
  `createBlock` (registry defaults + role presets), `layoutRows`
  (half-width pairing).
- `utils/template/blockRegistry.ts` — `BLOCK_TYPES`, one complete description
  per block:

| Field | Purpose |
|-------|---------|
| `type`, `name`, `description`, `icon` | Key and German display texts. |
| `limits` | `{ max, required }`, enforced by `blockValidation.ts`. |
| `defaultData` / `rolePresets` | Initial `data`; text fields hold `{{variables}}`, never sample literals. |
| `defaultConfig` | Initial `config` incl. `format`. |
| `formatDefaults` | Font defaults when `config.format` lacks a key (same as Java). |
| `fields` / `settings` | The config panel's form (label, kind, options, help, `showIf`). |
| `render(data, config, ctx)` | Preview HTML. `data` arrives variable-resolved and escaped (`renderBlockPreview.js`); `ctx` carries document data (items, VAT totals, number label, variables). Markup mirrors the Java renderer. |

The per-block reference (fields, settings, defaults) is
[`../reference/block-types.md`](../reference/block-types.md).

### Variables

`utils/template/variableRegistry.ts` lists the lowercase German variables, their
German chip labels, groups and accepted English aliases
([`../reference/variables.md`](../reference/variables.md)). In the
editor a variable is a chip (`VariableTextInput`); the field value is a
string that may contain `{{variable}}` placeholders, resolved at render
time — in the preview against the preview context, in the PDF against
the document.

### Backend render path

`pdf/TemplateBasedPdfGenerator` is the main entry point:

1. Load the invoice, its customer, its line items, and the owner.
2. Pick the template (`loadTemplateForInvoice`: per-document override,
   else the type default with valid blocks).
3. `generateHtmlFromBlocks` renders each block with one `VariableContext` (owner, customer,
   invoice) so every variable resolves in every block, then arranges the blocks
   (`layoutBlocks`: half-width pairs share a table row). The block renderers live in their own
   classes of `pdf/` (#84): `HeaderBlocks` (header with logo, address, document data),
   `ItemBlocks` (line items, totals), `TextBlocks` (payment, footer, notes); they read their
   settings through `BlockConfig`, resolve text through `TemplateVariables`, and the page gets
   `DocumentCss.BASE` plus the template's CSS.
4. `convertHtmlToPdf` (`XhtmlToPdf`) runs Flying Saucer with `RestrictedUserAgent`:
   only uploaded files (`/uploads/<name>`, read from `FILES_PATH`),
   `data:` images and the renderer's own classpath stylesheet are
   loaded — no network, no other files.

`POST /api/templates/preview` renders an unsaved draft through the
same steps with a built-in sample document or a given invoice (the
editor's "PDF-Vorschau").

The Java renderer and `blockRegistry.ts`'s `render` are separate
implementations of the same markup. They are kept in sync by the
renderer parity test: `backend/src/test/resources/template-parity/cases.json`
is rendered by `TemplateParityTest` (Java) and
`frontend/src/utils/template/templateParity.spec.js` with the same document data,
and both must show the same texts and style declarations. Adding or
changing a block means changing both renderers and adding a case (see
[`../guides/extending.md`](../guides/extending.md)).

## The "no hardcoded fallbacks" rule

This is the single most important invariant in the template system, and
it appears in `AGENTS.md` and in the block renderers:

> If no template exists in the database, throw an exception. Never
> substitute placeholder data.
>
> If a template field is empty, don't render it. Don't fall back to
> owner / customer data.

The exception for company data is `payment.data.iban`. Both renderers treat
a blank field as `{{iban}}` so the page agrees with the electronic invoice.
A literal IBAN in the selected layout supplies every `{{iban}}` on the page,
including the footer. With no payment block, a blank field or `{{ iban }}`,
the company profile supplies the account. If that value is empty too,
the payment line disappears and neither XML format names an account.

The consequences:

- `InvoiceTemplateRepository.findForDocument` checks the override, then calls
  `findDefaultByDocumentTypeId` for a company template with valid blocks. It does
  **not** fall back to inline HTML. If no block template is found, the
  PDF generation fails with an exception.
- Block renderers (frontend and backend) render a field only if it has
  a value. There is no "fall back to the customer's name if the field
  is empty" code. In the invoice-meta block, an empty number or date
  field shows the document's own value,
  because a document without its number or date is invalid.
- New blocks start with `{{variables}}`, never with sample values: the
  editor's old literal defaults (`INV-2026-001`, fixed dates) were
  printed on real invoices; the editor's `migrateBlock` replaces them in a
  template it opens.

The editor's sample data (`SAMPLE_DATA`) only feeds the preview.

## Variable substitution

- `{{ name }}` with spaces equals `{{name}}`.
- **Unknown variables are removed from the PDF** and flagged in the
  editor (red chip, warning) — a typo never reaches a customer, and the
  author still sees it.
- Resolved values are HTML-escaped before they enter the markup; config
  labels and titles are escaped too, colors must be hex colors and font
  names plain names.

## Where the editor meets the renderer

| Concern | Frontend | Backend |
|---------|----------|---------|
| Block types | `blockRegistry.ts` (`BLOCK_TYPES`, preview `render`) | `HeaderBlocks` / `ItemBlocks` / `TextBlocks` `render*` |
| Layout | `blockModel.layoutRows` / `composePageHtml` | `TemplateBasedPdfGenerator.layoutBlocks` |
| Variables | `variableRegistry.ts`, `renderBlockPreview.js` | `TemplateVariables.replace` |
| Config UI | `BlockConfigPanel.vue` (generated from `fields` / `settings`) | n/a — the backend trusts the JSON it receives, but escapes and validates what it prints |
| Template CSS | `scopeCss.js` (preview only) | `DocumentCss.forStyleElement` + `RestrictedUserAgent` |
| Parity | `templateParity.spec.js` | `TemplateParityTest` (shared `template-parity/cases.json`) |
| Default templates | `templatePresets.js` (new templates) | SQL seeds; `TemplateBlocksBackfill` fills templates without blocks |

## Limits and known issues

- The PDF renderer only has the standard PDF fonts (Helvetica, Times,
  Courier); other fonts print in the font of their generic family.
- No repeating page header / footer and no fixed DIN 5008 address
  window: blocks flow from top to bottom.

**Next:** [`document-pipeline.md`](./document-pipeline.md) — the PDF
generation, XRechnung output, and the mail subsystem.

## Per-document layout override

Global templates serve most invoices, but occasionally a single document
needs a one-off layout — a custom header banner, a tweaked footer, a
different column set on the line-items table. To support this without
forcing the user to author a new global template, an `invoice` can carry
its own template reference that overrides the type-default picker.

### Data model

Two columns participate:

- `invoice.template_id INT NULL` — the per-document override. `NULL`
  means "use the type default" (the pre-existing behaviour).
- `invoice_template.is_document_specific TINYINT(1) DEFAULT 0` — marks a
  template row as a clone scoped to one document. Per-document clones
  are hidden from the global `/templates` list by default.

The override is not enforced as a foreign key (matches the
`document_type_id` convention). The lifecycle hooks described in
[Per-document override cleanup](#per-document-override-cleanup) below
make up for the missing FK by nulling references and removing orphan
clone rows on delete.

### Three user flows

The `DocumentModal` (`frontend/src/components/documents/DocumentModal.vue`)
exposes a "Layout" collapsible section (`DocumentLayoutSection.vue`) with three controls:

1. **Standardvorlage für diesen Dokumenttyp** (radio) — clears the
   override (`template_id = null`). This is the default.
2. **Gespeicherte Vorlage verwenden** (radio + dropdown) — picks a
   global template for the document's type. The dropdown is fed by
   `GET /api/templates/by-type/{documentTypeId}`, which excludes
   per-document clones from other documents.
3. **Layout für dieses Dokument anpassen…** (button) — opens the
   full `TemplateEditor` against the document's currently-effective
   template as a draft (the type default if no override is set, or
   the existing clone if one is). The button is disabled for unsaved
   documents (a server-side clone needs an existing `invoice.id` to
   attach to). The clone row is **not** created when the editor
   opens — see [Editor save flow](#editor-save-flow-spa-must-persist-editor-edits).

The "Layout" section collapses by default to keep the form uncluttered
for users who don't need it.

### Render path

`TemplateBasedPdfGenerator.loadTemplateForInvoice(Invoice)` (package
`de.billery.pdf`) resolves credit notes through the cancelled invoice and delegates
template selection to `InvoiceTemplateRepository.findForDocument`, also used
for payment data. The repository checks `invoice.templateId` first. If the referenced
template is missing or has no usable block JSON, it logs a warning and
falls back to the type-default picker. The picker also handles documents
without an override. Both live PDF generation (`generatePdfInvoice`)
and the save-time snapshot
(`DocumentService.generateAndStoreRenderedHtml`) go through this helper,
so the override is honoured on download **and** the
`invoice.rendered_html` snapshot is regenerated consistently when the
template changes.

### Clone semantics

`InvoiceTemplateController.cloneForDocument` (via its private
`buildCloneFromSource`) performs a deep copy of the source's content columns (`blocks`,
`html_content`, `css_content`, `header_html`, `footer_html`, all four
margins), prefixes the name with `[doc #<docId>]` for traceability,
resets `is_default = 0` and sets `is_document_specific = 1`. The
controller endpoint is `POST /api/templates/from-document/{documentId}`
with body `{"sourceTemplateId": int | null, "templateData": InvoiceTemplateDto?}`.
A null `sourceTemplateId` resolves to the document's type default
server-side. When `templateData` is provided, the controller applies it
on top of the source's content (its `id` is ignored — the new row always
gets a fresh id) so the SPA can submit a freshly-edited template in
one round trip. The "Customize…" button works for both new overrides
and "edit the override I already have" flows — re-clicking it on a
document that already has an override just reopens the existing clone
in the editor (no new row is created); saving the editor then forwards
to `templateAPI.updateTemplate(...)`.

### Editor save flow (SPA must persist editor edits)

`TemplateEditor` is a pure presentational component: it owns its own
form, emits a `save` event with the edited template, and otherwise
has no awareness of the SPA's services. **The parent component is
responsible for forwarding the save event to the server.** For the
global editor at `/templates`, that's `TemplatesView.handleSave`,
which calls `templateAPI.updateTemplate(editingTemplate.id, templateData)`.
For the per-document editor mounted from `DocumentModal`, that's
`DocumentLayoutSection.onCustomTemplateSaved`, which dispatches on
`editingIsNewOverride`:

- **New override (`editingIsNewOverride === true`)** — the user opened
  the editor on something shared: the type default, or a saved template
  chosen in the picker (`documentSpecific` false). The shared template
  is never written from here. On save, the modal
  calls `templateAPI.cloneForDocument(invoice.id, sourceId, savedTemplate)`.
  The server creates a fresh `invoice_template` row, applies the
  editor's content on top of the source, sets
  `is_document_specific = 1`, persists `invoice.template_id`, and
  regenerates `rendered_html` — all in one call.
- **Editing existing override (`editingIsNewOverride === false`)** —
  the chosen template is the document's own clone (`documentSpecific`). On save, the modal
  calls `templateAPI.updateTemplate(form.value.templateId, savedTemplate)`.
  The editor's edits land on the existing row in place; no new clone
  is created.

**The clone / `template_id` write is deferred to editor save.** Opening
the editor does not bind the document to a clone — only saving does.
Cancelling the editor (clean or dirty, via "Abbrechen" or "Verwerfen")
leaves the document and the database untouched, so a user can open
the editor, change their mind, and back out without leaving a half-
adopted override behind.

The editor's local form has no `id` field. The clone's id is owned by
the modal (in the new-override case, the server returns it in the
`cloneForDocument` response; in the edit case, it lives in
`form.value.templateId`). The endpoint uses the URL path parameter for
the id (`InvoiceTemplateController.updateTemplate` does
`template.setId(id)`), so the editor's id-less body is harmless.

Forgetting the `updateTemplate` call in `onCustomTemplateSaved` is a
silent no-op — the editor's edits are dropped, the clone's `blocks`
column stays byte-for-byte equal to the source, and the PDF keeps
rendering with the global look. This was the 2026-06-20 bug: the
handler only re-fetched the template, never persisted the edits.
Diagnosed via repeated rounds of `console.log` instrumentation
(now removed); the fix is the `updateTemplate` call inside the
`else` branch of `onCustomTemplateSaved`.

**The editor's `form` must also carry the `documentSpecific` flag
through the save payload.** Without it, the controller's
`convertFromDto` defaults the flag to `false` and the first save
silently demotes a per-document clone to a global one (it would then
appear in `GET /api/templates` for every user, not just the toggle
view). `templateForm.formFromTemplate` copies the template's `documentSpecific`
into the form; `templatePayload` spreads the form into the emitted payload so the
flag reaches the server.

### Clone inheritance

For same-type duplicates and recurring drafts, `DocumentCopier` copies a
private layout in the document transaction. Each draft gets its own
template ID with the same content. A chosen company template keeps its
ID, and a document using the type default keeps a null reference.

On upgrade, PostgreSQL V16 and the desktop H2 startup migration keep the
first document by ID on each shared private layout and give every other
document an identical private copy. This changes only the binding on the
document, leaving frozen snapshots intact. Subsequent desktop starts
skip layouts with a single reference.

### Per-document override cleanup

The `invoice.template_id` column is not a foreign key, so without
explicit cleanup both directions of the lifecycle leak rows:

- **Deleting a template via `DELETE /api/templates/{id}`** — the
  controller first calls `InvoiceRepository.nullTemplateIdForTemplate(id)`,
  which sets `template_id = NULL` on every invoice that referenced the
  template. The renderer then falls back to the type default at PDF
  time. The number of
  affected invoices is logged.
- **Deleting a document via `DELETE /api/invoices/{id}`** — the
  lifecycle service deletes the draft, then removes its private layout
  only if no remaining document references it. Chosen company templates
  stay available even when their last reference disappears.

The combined effect: deleting a document does not leave an orphan
clone row behind, and deleting a template does not leave dangling
`template_id` integers on referencing invoices.

### Visibility

`/templates` calls `GET /api/templates` which by default filters out
per-document clones. A "Dokument-spezifische Vorlagen anzeigen" toggle
sends `?includeDocumentSpecific=true` to reveal them, each tagged with
an orange "Dokument-spezifisch" badge in the grid
(`frontend/src/views/TemplatesView.vue`). Per-document
clones can be edited or deleted. Only company templates offer "Als Standard".
Creating a document layout as default or promoting one returns HTTP 400
(`request.templateDefaultScope`) and preserves the company default.

### PDF download path and snapshot

The PDF download endpoint
(`api/controller/InvoiceController.java:195`) branches on
`invoice.templateId`. If the override is set, the endpoint calls
`pdfGenerator.generatePdfInvoice(invoice)` (which uses
`loadTemplateForInvoice` and picks up the current override template).
Otherwise it uses the save-time `rendered_html` snapshot — the existing
behaviour, which freezes the document at save time so the PDF is
consistent if the *global* template is later edited.

The "Customize layout for this document…" endpoint
(`InvoiceTemplateController.cloneForDocument`) persists the
`template_id` association and regenerates the snapshot when the user
**saves** the editor (the clone is deferred to save — see
[Editor save flow](#editor-save-flow-spa-must-persist-editor-edits)),
so the override takes effect without a second document save.

### XRechnung

The XRechnung generator (`einvoice/XRechnungGenerator.java`) works on
the invoice, its items and the frozen seller / buyer data and does **not**
consult the block template, so the override has no effect on the XML output. That
is correct: XRechnung is a fixed-schema data format, not a layout.

## GiroCode for SEPA transfers

Enable **Show GiroCode** in the payment block to print a scannable EUR transfer.
The option defaults to off, including on templates saved before it existed.
The beneficiary comes from the seller. The IBAN follows DocumentIban, including layout literals and the frozen seller account. The block supplies the
optional BIC. The reference is the invoice number. Invoices, partial invoices
and final invoices use the outstanding balance after payments. Dunning letters
use the current principal of the original invoice plus this and all earlier fees. Reversals count toward net payments. Paid or cancelled invoices suppress the transfer even if fees remain. Missing company
details, a missing number, a non-positive balance or an unsupported document
type leave the code out. Sample previews never generate a transfer.
The IBAN must have a SEPA country prefix and a valid checksum. A supplied
BIC must have the standard eight or eleven characters.

The issued PDF retains the payment data frozen at issue. Later payments affect only live previews. Changing the company account leaves the issued account frozen. Before releasing a
change to this format, scan an invoice and a dunning letter in two banking apps
and compare recipient, IBAN, amount and reference with the documents.

## Implementation notes
- **GiroCode (#141)**. The payment setting is `showGiroCode`. Java encodes EPC
  version 002 in UTF-8 with ZXing Core 3.5.3 (Apache-2.0, backend runtime
  dependency included in the Maven SBOM). The maximum payload is 331 bytes.
  Java decodes the rendered PNG with automatic finder detection. If detection
  fails, it tries the standard QR masks with unchanged data and error correction
  level M. If none round-trips the payload, the image is omitted.
  `DocumentPage` wraps the rendered blocks, including the embedded PNG, in
  the XHTML saved at issue. For the editor, `GET /api/invoices/{id}/girocode`
  returns `image` as a PNG data URI or null. Each image comes with its encoded IBAN. The SPA hides the image whenever the displayed account differs. The BIC comes from the effective
  saved template. Unsaved BIC edits take effect on the next load after saving.
  The SPA only displays this image in live mode with the option enabled.
  Failure to load the image leaves the editor usable.
  Both renderers keep the 30 mm image beside the payment details in one table row.
  Template export and PDF preview without a document explicitly use sample mode,
  which suppresses transfers even when the company has a real IBAN. Amounts
  with fractional cents are omitted to avoid rounding a transfer.


- **Company defaults (#186)** — The editor, cloning without an explicit source and PDF rendering use `InvoiceTemplateRepository.findDefaultByDocumentTypeId`. It skips document layouts even when legacy data marks one as default. Among company templates with block content, it prefers the default, then sorts by name and ID. Reading leaves legacy flags unchanged.

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **Per-document template override** — `invoice.template_id` (nullable) lets a single document override the type-default template. Resolved by `TemplateBasedPdfGenerator.loadTemplateForInvoice` at render time; a missing or empty override falls back to the type default with a warning. Saved-time `rendered_html` snapshots are regenerated through the same helper, so the snapshot stays consistent. The clone flow is **deferred to editor save**: `DocumentLayoutSection.openCustomize` only loads a template to populate the editor as a draft (the existing clone when the document has one; otherwise the type default or the saved template chosen in the picker, which saving copies and never changes); the clone row + `template_id` association + snapshot regeneration only happen on `onCustomTemplateSaved` via the `POST /api/templates/from-document/{documentId}` endpoint, which accepts an optional `templateData` body to apply the editor's draft in a single call. Cancelling the editor (or closing it via the dirty-state dialog's "Abbrechen" / "Verwerfen" buttons) leaves the document and the database untouched — no orphan row, no half-applied `template_id`. The PDF download endpoint (`InvoiceController.downloadInvoicePdf`) prefers fresh generation over the save-time snapshot when the invoice has a `template_id` — the snapshot's purpose (freezing the document at save time) is the wrong invariant for per-document overrides, where the user wants the latest version of the override template. Per-document clones are tagged with `invoice_template.is_document_specific = 1` and hidden from `GET /api/templates` by default; `GET /api/templates/by-type/{id}` always excludes them so the document modal's picker never offers another document's clone. The document modal's "Layout" section is `DocumentLayoutSection.vue` (picker, "Anpassen…" and the template editor dialog); the per-document clones surface in the `/templates` view only when the "Dokument-spezifische Vorlagen anzeigen" toggle is on. `DocumentCopier` duplicates private layouts for same-type copies and recurring drafts while retaining references to company templates (see [Clone inheritance](#clone-inheritance)). XRechnung reads the seller IBAN frozen from the selected layout at issue. The SPA's "Layout" section has two confirmation guards to prevent accidentally discarding a per-document override: clicking the "Standardvorlage für diesen Dokumenttyp" radio on a document that already has an override asks for confirmation (`DocumentLayoutSection.onLayoutModeDefault`); the `submit()` method also catches every other path that could silently null `templateId` (Guard D in `DocumentModal.submit`, a safety net for stale modal resets, dropdown deselects, etc.). The backend has no opinion — it just persists what the SPA sends. **Editor edits to the override are persisted by the SPA, not the editor itself**: `TemplateEditor` only emits a `save` event with the edited form; `DocumentLayoutSection.onCustomTemplateSaved` is responsible for forwarding it. The handler dispatches on `editingIsNewOverride`: when the document had no override yet, the handler calls `templateAPI.cloneForDocument(invoice.id, sourceId, savedTemplate)` (single round trip: the server creates the clone, applies the editor's content, persists `template_id`, regenerates the snapshot); when the document already had an override, the handler calls `templateAPI.updateTemplate(form.value.templateId, savedTemplate)` and the editor's edits land on the existing clone. The editor's local form has no `id` field; the URL path parameter is the source of truth. Forgetting the `updateTemplate` call is a silent no-op — the clone's `blocks` / `cssContent` stay byte-for-byte equal to the source, and the PDF keeps rendering the global look. This was the 2026-06-20 bug. **The editor's form must round-trip the `documentSpecific` flag** (carried in `templateData`); the controller's `convertFromDto` would otherwise default a missing flag to `false` and silently demote a per-document clone to a global one on the first save. This is verified by `TemplateEditor.spec.js > emits documentSpecific in the save payload` and `DocumentLayoutSection.spec.ts > saving writes the editor form into the copy`.

- **Per-document override cleanup** — Deleting a template via `DELETE /api/templates/{id}` nulls `invoice.template_id` on every referencing invoice (`InvoiceRepository.nullTemplateIdForTemplate`), so the renderer falls back to the type default at PDF time. Deleting a document via `DELETE /api/invoices/{id}` cleans up the document's per-document clone row (if any) — the lifecycle service only deletes unreferenced `invoice_template` rows where `is_document_specific = 1`, so a global template that happens to be referenced is left alone. Net effect: no orphan clone rows after document delete, no dangling `template_id` integers after template delete.

- **Live preview in the per-document editor** — `DocumentLayoutSection.openCustomize` builds a `liveData` object (`variables`, `totals` with the server's `vatGroups` and the legal note, `items` with per-line `taxRate`, `invoiceId`) via `buildPreviewVariables` / `buildLineItemsData` in `utils/template/invoiceVariables.ts` and passes it as the `:live-data` prop on `TemplateEditor`. It only enters the preview context (`utils/template/previewData.ts > buildPreviewContext`: sample → owner → live); the saved `blocks` JSON is never mutated with the real-document values, so per-document clones don't leak their source's data into the stored template. With `liveData` the editor hides the document-type select and the "Standard" checkbox.

- **Template editor model** — details in [`docs/reference/editor.md`](../reference/editor.md). `form.blocks` array order **is** the block order (`order` is read once by `blockModel.normalizeBlocks` and written by `serializeBlocks`; never sync both while editing). The selection is an id; `BlockConfigPanel` emits a changed copy of the block and keeps no copy of its own. Undo/redo (`useHistory`) and the unsaved-changes guard watch `form`. Saving is blocked by `blockValidation.ts` errors (required `invoice-meta` / `line-items` / `totals`, `limits.max`). Template CSS reaches the preview only through `scopeCss`.

- **Renderer parity** — the editor preview (`blockRegistry.ts` `render`, via `renderBlockPreview.js`) and the PDF (`HeaderBlocks` / `ItemBlocks` / `TextBlocks` `render*`) are two implementations of the same markup. `backend/src/test/resources/template-parity/cases.json` is rendered by `TemplateParityTest` (Java) and `frontend/src/utils/template/templateParity.spec.js`; both must show the same texts and styles. Any block or format change goes into both renderers plus a parity case.

- **NO HARDCODED FALLBACKS** — applies to the **render path** only. If no template exists in DB, throw an exception. Never substitute placeholder data. The template editor's preview uses sample data (`SAMPLE_DATA`, `previewData.ts`) — do **not** apply the same rule to the editor preview. But block **defaults** are stored in templates and printed: new blocks hold `{{variables}}`, never sample literals (the old `INV-2026-001` defaults were printed on real invoices; the editor's `migrateBlock` still replaces them in a template it opens).
- **USE ONLY USER-CONFIGURED DATA** — if a template field is empty, don't render it. Don't fall back to owner/customer data.
- Template variables use **German names** in `{{curly_braces}}**: `{{firma}}`, `{{kunde}}`, `{{rechnungsnummer}}`, `{{betrag}}`, etc. Full list in [`docs/reference/variables.md`](../reference/variables.md). One variable set: `utils/template/variableRegistry.ts` (the former uppercase aliases `OWNER_COMPANY` … and `/api/documents/variables/*` are gone). The canonical date variables are `rechnungsdatum` and `faelligkeitsdatum`.
- Block types are described completely in `src/utils/template/blockRegistry.ts` (`defaultData` / `defaultConfig`, `fields` / `settings` for the generated config panel, `limits`, `formatDefaults`, preview `render`). A new config option goes into `defaultConfig` **and** `settings` (`blockRegistry.spec.js` fails otherwise), into the JS `render` and the Java `render*` method, plus a parity case. `BlockConfigPanel.vue` needs no change.
- **Variables in the editor are chips** (`VariableTextInput`): users never see `{{braces}}`; labels and groups come from `variableRegistry.ts` (`getPickerGroups`, `getChipLabel`, `isKnownVariable`). Spaces inside the braces are ignored by both renderers.
- **Editor dirty state** — `src/composables/useUnsavedChangesGuard.ts` is the canonical place for any new in-modal editor. The composable returns `requestClose(): Promise<'save'|'discard'|'cancel'>` so editors can map each action to the right emit, plus an `isDirty` computed and a `showConfirm` ref. Parents must forward their cancel / backdrop-click handlers to the editor's exposed `requestClose()` method instead of closing the modal directly. The editor keeps the guard (and the history) in `markRaw()`, so their inner refs are not unwrapped. The dialog (`UnsavedChangesDialog.vue`) sits at `z-index: 1100`, above the parent modal's `z-index: 1000`.
