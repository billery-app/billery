# Document Pipeline

> **Status:** chapter 6 of the `docs/architecture/` series.
> **Audience:** contributors and maintainers.
> **Scope:** HTML → PDF, XRechnung XML, DOCX / ODT import and export, and
> the mail subsystem. Replaces the deleted
> `backend/docs/LaTeX_PDF_Generation.md`, which described a
> superseded LaTeX-based path.
> For the higher-level system view see [`overview.md`](./overview.md).
> For the template data that flows through this pipeline see
> [`template-system.md`](./template-system.md).

## Pipeline overview

The "document pipeline" is the chain that turns an `Invoice` and a
template into a deliverable for the recipient.

```mermaid
flowchart LR
    subgraph SPA
        UI[Template editor / invoice list]
    end

    subgraph "Spring Boot :8080"
        IC[InvoiceController]
        DC[DocumentController]
        TBP[TemplateBasedPdfGenerator<br/>Flying Saucer]
        XRG[XRechnungGenerator]
        DCS[DocumentConversionService<br/>DOCX/ODT import]
        TX[TemplateExporter<br/>DOCX/ODT export]
        SM[SmtpMailProvider<br/>(not yet wired)]
    end

    DB[(PostgreSQL)]
    SMTP[(SMTP server<br/>(not yet wired))]
    File[(./uploads)]

    UI -- "GET /api/invoices/{id}/pdf" --> IC
    IC --> TBP
    TBP -- "JDBC" --> DB
    TBP -- "PDF bytes" --> IC
    IC -- "application/pdf" --> UI

    UI -- "GET /api/invoices/{id}/xrechnung" --> IC
    IC --> XRG
    XRG -- "XML string" --> IC
    IC -- "application/xml" --> UI

    UI -- "POST /api/documents/import (file)" --> DC
    DC --> DCS
    DCS -- "template or sections" --> DC
    DC -- "JSON (nothing stored)" --> UI

    UI -- "POST /api/templates/{id}/export<br/>GET /api/invoices/{id}/export" --> TX
    TX -- "DOCX/ODT (laid out like the PDF)" --> UI

    UI -. "POST /api/invoices/{id}/mail<br/>(endpoint not yet wired)" .-> IC
    IC -. SM
    SM -. "SMTP" .-> SMTP

    UI -- "POST /api/upload" --> FU[FileUploadController]
    FU --> File
```

The "issue an invoice" sequence diagram in
[`overview.md`](./overview.md) is the canonical end-to-end trace.

## PDF generation

### `TemplateBasedPdfGenerator`

`pdf/TemplateBasedPdfGenerator.java` is the production entry point
for invoice PDF generation. The method:

1. Loads the `Invoice` (already in scope as the argument), the
   `Customer`, the `Owner` (via `getOwner()`), and the `InvoiceItem`s
   for the invoice.
2. Calls `loadTemplateForInvoice(invoice)` to pick the template. The
   helper first honours `invoice.templateId` (per-document override; see
   [`template-system.md > Per-document layout override`](./template-system.md#per-document-layout-override));
   if the override is null, missing, or has no usable block JSON, it
   uses the type default via `InvoiceTemplateRepository.findForDocument`. The
   picker considers only company templates with valid blocks, preferring
   the default and then ordering by name and ID. The generator throws
   if no usable template is found (the "no hardcoded fallbacks" rule from
   [`template-system.md`](./template-system.md)).
3. Calls `generateHtmlFromBlocks(template, invoice, customer, owner, items)`
   to produce an HTML string. Before VAT calculation, `TemplateBlockPreparation`
   parses a fresh list and sorts it stably by `order` (default zero).
   When both blocks exist, it removes the last header’s legacy `layout`
   and moves its `invoiceTitle` to the last `invoice-meta` if both have
   data and the destination has no title key. Credit notes and billing
   series then override the title in every meta block with data, with
   credit notes taking precedence. The block-to-HTML conversion is a
   `switch` over block type; every branch resolves the `{{variable}}`
   placeholders in the block's `data` against one `VariableContext`
   (owner, customer, invoice — so any variable works in any block;
   unknown ones are removed), escapes the result, and renders the
   block. `layoutBlocks` then puts consecutive half-width blocks
   (`config.width = "half"`) side by side in table rows.
4. Calls `convertHtmlToPdf(htmlContent)` which uses Flying Saucer's
   `ITextRenderer` (with `RestrictedUserAgent`, see below) to turn the
   HTML into PDF bytes.

`POST /api/templates/preview` runs steps 3–4 for an unsaved template
draft (body `{ templateData, invoiceId }`; without `invoiceId` a
built-in sample document is used) and returns the PDF. Nothing is
stored; the template editor's "PDF-Vorschau" uses it. 400 without
template data, 409 when the draft has no blocks or no company data
exists.

Both the live PDF generation (`generatePdfInvoice`) and the save-time
snapshot (`DocumentService.generateAndStoreRenderedHtml`,
`backend/src/main/java/de/billery/document/DocumentService.java:259-269`)
go through `loadTemplateForInvoice`, so a per-document override is
honoured on download **and** the `invoice.rendered_html` snapshot is
regenerated consistently when the template changes.

The renderer is a **Java** implementation, not a re-use of the
frontend's `BLOCK_TYPES[i].render`. Adding a new block requires
implementing it in both places — see
[`../guides/extending.md`](../guides/extending.md) for the recipe.

### Sub-items in the PDF

`ItemBlocks.renderItemRow` walks the `InvoiceItem`
tree recursively. Child rows are rendered immediately after their
parent, indented in the description cell (`padding-left: 32px`,
smaller font, grey colour). The XRechnung generator flattens the tree:
every priced sub-item becomes its own invoice line, and the text of a
`CUSTOM` note becomes the line note (BT-127) of the line above it.

### `item_type = CUSTOM` rows in the PDF

A `CUSTOM` ("Freitext") note row is rendered as a **single merged
cell** that starts at the "Menge" column and spans the rest of the
table. `renderItemRow` dispatches to `ItemBlocks.renderNoteItemRow`
(`ItemBlocks.java`) which:

- keeps a one-cell `Bezeichnung` column for the note's title,
- emits one `<td colspan="N − 1">` for the description, so the
  numeric columns (Menge / Einheit / Preis / Gesamt) are absent
  from the row,
- styles the merged cell with a light amber background
  (`#fffbeb`) and `white-space: pre-wrap` so author-entered
  newlines survive in the PDF,
- applies `padding-left: 32px` to the merged cell for child rows
  so the tree indent is preserved,
- HTML-escapes the user-entered text (a note is the first place
  in the line-item table where free-form user input is rendered).

If the "Menge" column is hidden by the block config, the merge
falls back to starting at column index 1 (i.e. directly after
"Bezeichnung"). An empty name or description renders an empty
cell — no placeholder text is injected.

### `InvoicePdfGenerator`

`pdf/InvoicePdfGenerator.java` is the **legacy** PDF generator. The
class-level comment in the file says it produces "professional PDF
invoices without LaTeX dependency", which is a leftover from the
LaTeX era. The class is still wired up (the file exists) but the
current path goes through `TemplateBasedPdfGenerator` instead. Treat
`InvoicePdfGenerator` as deprecated; new work should call
`TemplateBasedPdfGenerator`.

### Flying Saucer

Flying Saucer (`org.xhtmlrenderer.pdf.ITextRenderer`) renders XHTML to
PDF via OpenPDF (Flying Saucer 10.x). Practical consequences:

- The HTML must be **well-formed XHTML** — every tag closed, every
  attribute quoted, no custom elements. The block-to-HTML output in
  `generateHtmlFromBlocks` is written to satisfy this.
- Inline `style="..."` is supported; `<style>` blocks in the
  document head are honoured.
- Margins come from `invoice_template.margin_*_mm` (default 10 mm
  each side) and are applied as padding of the `.invoice-box` page
  wrapper.
- **No flexbox / grid.** Layouts use tables (header, half-width rows).
- **Fonts:** every `font-family` carries its generic family
  (`genericFontFamily`), and the generic families print in Liberation
  Sans, Serif and Mono, embedded into the PDF (`pdf/EmbeddedFonts`, SIL
  Open Font License, `src/main/resources/fonts/liberation/`). They have
  the glyph widths of Helvetica / Arial, Times and Courier, so the layout
  is the one the standard PDF fonts gave. `EmbeddedFonts` replaces
  Flying Saucer's built-in (never embedded) families under their own
  names, so HTML and CSS are unchanged.
- **PDF/A-3b:** every PDF is PDF/A-3b (ISO 19005-3): embedded fonts,
  sRGB output intent and XMP metadata (`renderer.setPdfAConformance`;
  OpenPDF refuses to write a font that is not embedded). veraPDF checks
  the PDFs of every tax case in the `xrechnung` CI job.
- **Resources (`RestrictedUserAgent`):** template content is user
  input, so the renderer never touches the network or arbitrary files.
  It loads only uploaded files (any URI whose path is
  `/uploads/<name>`, read from `FILES_PATH` — host and port of the
  stored logo URL are ignored), embedded `data:` images, and classpath
  resources the class loader itself returns (Flying Saucer's default
  XHTML stylesheet; without it `<style>` content prints as text). Remote
  logos, `@import` and `url(http…)` in template CSS are not loaded.
- **Template CSS** is embedded with `<` and `&` CSS-escaped
  (`DocumentCss.forStyleElement`), so it can neither break the XML parse nor
  close the `<style>` element.

### OpenPDF

OpenPDF is a dependency of the project (referenced in
[`overview.md`](./overview.md)) and is used by the DOCX / ODT
conversion path indirectly through document parsing. The main PDF
output goes through Flying Saucer, not OpenPDF. If you need to add
direct OpenPDF calls, look for existing usages in
`template/DocumentConversionService` first.

## The document PDF and ZUGFeRD

`document/DocumentPdfService` is the one place that decides which PDF a
document gets; the download (`GET /api/invoices/{id}/pdf`) and the GoBD
export use it. Issued invoices and credit notes render their issue-time
snapshot, drafts the current state, offers and cost calculations their
snapshot unless they have a per-document template.

An **issued invoice or credit note whose data suffices for an XRechnung
is a ZUGFeRD 2.x / Factur-X invoice**: the PDF/A-3b with the XRechnung
in CII syntax attached (`einvoice/CiiGenerator`,
`pdf/FacturXEmbedder`). Profile `XRECHNUNG`, attachment
`xrechnung.xml` (the file name ZUGFeRD prescribes for that profile),
`/AFRelationship /Alternative`, listed in the catalog's `/AF` and in
the embedded-files name tree, XMP with the `fx` properties and their
PDF/A extension schema. The XML is an e-invoice in its own right; the
page is its readable copy. Without complete data (see **Required data**
below) the PDF has no attachment and the download still works; drafts,
offers and cost calculations never have one. The attachment's dates
are the invoice date, so every download gives the same file.

`ZugferdTest` downloads the PDF of every tax case, takes the XML out and
compares it field by field (39 business terms: number, dates, payment terms, parties,
every total, the VAT breakdown, every line) with the UBL XRechnung, and
with the text on the page (number, buyer, net, gross, every VAT amount,
every line total). The `xrechnung` CI job also runs the attached XMLs
through the KoSIT validator (scenario EN16931 XRechnung (CII)) and the
PDFs through veraPDF.

## XRechnung

For [progress billing](../reference/document-types.md#progress-billing), both
syntaxes keep the full line totals and VAT. BT-113 is the gross of previously
received advances, BT-115 is the balance, and BT-22 lists the references,
net amounts, VAT amounts and gross amounts. The PDF inserts this statement
before the totals even when a template omits the notes block. Review the
transitional rule before 1 July 2030
([BMF letter of 15 October 2026](https://www.bundesfinanzministerium.de/Content/DE/Downloads/BMF_Schreiben/Steuerarten/Umsatzsteuer/Umsatzsteuer-Anwendungserlass/2026-10-15-obligatorische-elektronische-rechnung.pdf?__blob=publicationFile)).

`einvoice/XRechnungGenerator.java` produces the XRechnung XML
output required for German government e-invoicing; `CiiGenerator`
writes the same document in CII syntax for the ZUGFeRD PDF, with the
same data, rules and required fields.

- **Endpoints:** `GET /api/invoices/{id}/xrechnung` returns the UBL
  XML of an issued invoice or Stornorechnung (409 with the missing
  fields otherwise); `GET /api/invoices/{id}/xrechnung/check` lists
  what is missing (also for drafts, so the SPA can warn before
  issuing). `EInvoiceService` orchestrates; the generator itself is
  pure (no database access).
- **Syntax:** XRechnung 3.0 (CIUS of EN 16931), UBL 2.1. Invoices are
  `ubl:Invoice` (type 380), credit notes `ubl:CreditNote` (type 381)
  with `BillingReference` to the cancelled invoice. Customization ID
  `urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0`.
- **Frozen data:** issued documents use the seller and buyer frozen in
  `invoice.party_snapshot` at issue (`PartySnapshot`); the items are
  immutable anyway, so every download produces the same XML. Legacy
  documents without a snapshot use the current master data.
- **VAT:** one `TaxSubtotal` per rate group from `VatCalculator`
  (category `S`); Kleinunternehmer and tax-exempt documents use
  category `E`, reverse charge `AE`, both with the exemption reason.
- **Required data** (`XRechnungGenerator.missingFields`): seller name,
  address, contact name, phone, e-mail, VAT ID or tax number; buyer
  name, address and e-mail (BT-49 electronic address); for reverse
  charge the buyer's tax ID. The Käuferreferenz (BT-10) is the
  customer's Leitweg-ID when set, otherwise the document number.
- **Buyer name (#119):** the buyer (BT-44) is the customer's display name:
  the company name of a company customer, "First Last" of a person. A
  company's contact person goes into BT-56 (UBL `cac:Contact/cbc:Name`, CII
  `ram:DefinedTradeContact/ram:PersonName`, written by `UblParties` and
  `CiiGenerator`) and into the snapshot's `buyer.contactName`.
- **Credit notes (#121):** a Stornorechnung names the buyer and seller of the
  invoice it cancels, in its XML (its party snapshot) and on its PDF and in
  its mail texts (`pdf/CreditNoteRendering`), even when customer or company data
  changed in between (GoBD: it reverses exactly that document). What the
  snapshot does not hold (website, logo) stays current.
- **Units:** `unitCode` maps German units (`Std`, `Stk`, `kg`, `m²`,
  `pauschal`, …) to UN/ECE Recommendation 20; unknown units become
  `C62` (one).
- **Limits:** seller and buyer are assumed to be in Germany (no
  country field).
- The generator does not consult the block template: XRechnung has
  its own schema.

Every change to either generator must keep
`VatAndEInvoiceTest.generatedXRechnungsPassTheKositValidator` and
`ZugferdTest` green (the `xrechnung` CI job runs both against the KoSIT
validator fetched by `scripts/fetch-kosit-validator.sh`); a new field goes into both
generators and into `ZugferdTest.FIELDS`.

## Document conversion (DOCX / ODT)

Templates and documents go to word processors as DOCX or ODT that look like their PDF; a
template comes back from such a file into a new template, and any other file (a letter from Word)
can start one too.

### Template export

**"DOCX" / "ODT" on a template card** (`TemplatesView`) → `POST /api/templates/{id}/export`
`{format, textFields}` (`TemplateExportController`). `textFields` names, per block type, the keys of
its text fields (`exportTextFields()` in `utils/documents/documentExchange.ts`, read from the
`fields` of `blockRegistry.ts`): the SPA knows the fields, the backend only marks what it is told.

1. **Mark** (`template/export/ExportMarkers`): the stored blocks in page order (`order`, as the
   renderer sorts them); every non-empty text field becomes `U+E000 bly_<block>_<key> U+E001
   value U+E002`, every `{{` in a string of the data `U+E003`. Private-use characters survive the
   renderer's escaping and appear in no template.
2. **Lay out** (`pdf/TemplateExportRenderer`): the marked template through the same
   `generateHtmlFromBlocks` as the PDF preview, with its sample line items and totals; masked
   variables are no variables, so the text shows the placeholders, not sample data. Flying
   Saucer lays the XHTML out (`XhtmlToPdf.laidOut`, the same renderer setup as the PDF, without
   writing one).
3. **Read** (`template/export/LayoutReader`, `TextFlow`, `Inlines`, `Styles`): the DOM gives
   order and text, the boxes the computed styles and widths, so there is no CSS engine of our
   own. Blocks become paragraphs (top and bottom margins the space around them, background,
   borders, alignment, line height), tables tables (widths from the boxes, auto margins = right
   or centred, cell padding, shading and borders), `br` a line break, `img` the picture read
   through the upload storage at its laid-out size; an element without a box (`display: none`)
   and text or a picture with `visibility: hidden` / `collapse` (which keeps its box) are not on
   the PDF and are left out. The font is the one the PDF really used: the PDF embeds Liberation Sans / Serif / Mono,
   which have the metrics of **Arial, Times New Roman, Courier New**, so a word processor breaks
   the lines where the PDF does. The page is A4 with the PDF's margins (the template's margins,
   the padding of `.invoice-box`; the right one keeps the content as wide as in the layout).
   The markers become bookmark start / end (a field may span paragraphs), the masked `{{` turns
   back.
4. **Write**: `DocxWriter` (Apache POI: direct formatting, fixed tables with a grid, an empty 1 pt
   paragraph between two tables, which Word and LibreOffice would otherwise merge, bookmarks,
   custom properties) or `OdtWriter` / `OdtStyles` (the XML written directly: automatic styles,
   `text:bookmark-start` / `-end`, the picture in `Pictures/`, user-defined properties in
   `meta.xml`).
5. **Template data** (`TemplateProperties`): format version (`Billery-Vorlage` = `1`), document
   type, margins, the template's CSS and the blocks as stored, as custom properties; values
   longer than 240 characters are split into numbered parts (Word allows 255 per property).
   Word and LibreOffice keep custom properties and bookmarks when they save, also when
   LibreOffice turns a DOCX into an ODT or back (tried with LibreOffice 7.4; Word is not tested
   automatically).

**Import** — "Neue Vorlage" → "Aus Datei übernehmen …" (`TemplateStartModal`) →
`POST /api/documents/import`: after the archive checks below, `TemplateImport` looks for the
template data; if it is there, it reads the text of every `bly_*` bookmark (DOCX through the
body in document order, deleted and moved-from runs skipped; ODT through `content.xml`, tracked
changes, notes and comments skipped; a paragraph end inside a field is a line break) and answers
`template` (`ImportedTemplate`: type, margins, CSS, blocks, `fields` `"3.companyName"` → text).
`templateFromFile` in the SPA puts each text into its block, only for a key that is a text field of
that block, and opens the editor with the result; nothing is stored until the user saves. A
bookmark the user deleted with its text leaves the field as exported. **Older exchange files
(one section per block) are not recognised as templates any more**: nobody had used them (decided
2026-12-12); they import like any letter.

**A letter from Word** (no template data) is read into **sections** as before:
`applySections(presetBlocks, sections)` fills the blocks of the chosen style: a heading that names
a block ("Kopfzeile", "Hinweise", case and a trailing colon ignored, German in every interface
language) maps its "Label: Wert" lines into that block's fields; every other line, and every
section whose heading is no block, becomes free text in the notes block, before its `{{notizen}}`.

### Document export

**"Als Word-Datei (DOCX)" / "Als LibreOffice-Datei (ODT)" in the "Mehr" menu of a document**
(`DocumentViewModal`, `composables/useWordExport.ts`) → `GET /api/invoices/{id}/export?format=`
(`DocumentWordExportController`): the XHTML the document's PDF shows (`DocumentPdfService.visibleHtml`:
the issued snapshot, the frozen offer, or a draft's current state) through steps 2 to 4 above,
without bookmarks and template data; the file is named like the PDF (`DocumentFileNames.withExtension`).
It is an **editable copy**: for an issued invoice or credit note the PDF (ZUGFeRD) and the
XRechnung stay the record and do not change (GoBD).

What `DocumentConversionService` reads (POI for DOCX, odfdom for ODT):

- **Headings** start a section: DOCX paragraphs whose style id or style name is a heading or
  title (`Heading1`, Word's German id `berschrift1`, `Title`), ODT `text:h`. Text before the first
  heading is a section without heading. Lists, tables (cell by cell, in reading order) and
  sections are read paragraph by paragraph; empty paragraphs are dropped; a line break inside a
  paragraph splits it. ODT spaces (`text:s`) and tabs are resolved.
- **Left out:** ODT comments, footnotes and the change-tracking store (`text:tracked-changes`,
  which holds *deleted* paragraphs), so deleted text never reaches a template; the DOCX import
  drops deleted runs (`w:del` / `w:delText`) and keeps inserted ones (`w:ins`). Fonts, bold and
  italic, list bullets and table structure are not carried.
- **ODT is read paragraph by paragraph** on purpose: odfdom 0.13 returns an empty
  `getTextContent()` for the `office:text` root. **Elements are matched by namespace URI and
  local name, never by prefix:** prefixes are free in XML, and odfdom keeps the first prefix it
  saw for a namespace for the whole process.
- **Every XML part is checked before parsing** (`checkXmlParts`, StAX with DTDs and external
  entities off, every `.xml` / `.rels` part):
  - **No `DOCTYPE`.** OOXML and ODF never use a DTD, so a part that declares one is refused
    before POI or odfdom reads the file: external entities (files, URLs), external DTDs,
    parameter entities and entity expansion cannot reach a parser. POI (DOCTYPE disallowed, also
    for parts with other names) and odfdom (resolves nothing) hold on their own as well;
    `DocumentImportXmlAttackTest` proves both layers.
  - **Nesting depth.** odfdom and POI both recurse over the XML nesting, so a deeply nested
    upload overflowed the stack inside the library; more than `MAX_ODT_DEPTH` (100) levels are
    refused.
  The archive limits come from `FileSecurityService`; a realistic template with a logo and a
  table passes them (`DocumentConversionServiceTest`).
- **A file without any text** answers 400 with "Das Dokument enthält keinen Text; es wurde keine
  Vorlage angelegt." (`EmptyDocumentException`); any other unreadable file 400 with a German
  message naming the accepted formats.

The legacy column `html_content` is not part of the exchange any more (it is still written by the
editor and read by nothing). There is one variable set, `utils/template/variableRegistry.ts`: the former
uppercase aliases (`OWNER_COMPANY`, …) and their endpoints `/api/documents/variables/*` are gone;
unknown variables in an imported file show up in the editor's validation.

## Mail subsystem

`mail/` sends plain-text mail with attachments through SMTP (Simple Java Mail on Angus Mail).
There are **two kinds of accounts, never mixed**:

| Kind | Configured by | Used for | Class |
|------|---------------|----------|-------|
| System account | the operator, `MAIL_*` environment ([`env-vars.md`](../reference/env-vars.md)) | system mails: today the SaaS invitations | `SmtpMailProvider` (`MailProvider`) |
| Company accounts | the company, Einstellungen → E-Mail-Versand → Absenderkonten (`mail_account`) | documents to the company's customers, test mails | `CompanyMailSender` |

Without a company account nothing is sent to customers: there is no fallback to the system account
(the dialog says so and links to the settings).

- `SmtpTransport` delivers one `MailMessage` through one `SmtpEndpoint` (host, port, security,
  login, sender). A connection per message, 15 s timeout.
- `MailHostPolicy` decides which servers a company account may name. Self-host and desktop: any
  (a relay on the same host is normal). Profile `saas`: only public addresses (IPv4 without the
  private, shared, reserved and documentation ranges; IPv6 by allow-list: global unicast `2000::/3`
  without `2001::/23`, `2001:db8::/32`, `2002::/16`, `3fff::/20`), ports 25 / 465 /
  587 / 2525 and an encrypted connection, checked when the account is saved **and** on every
  connection by a guarded socket factory, at the moment the socket connects to the resolved
  address (so DNS rebinding cannot reach the operator's network). The factory is put into the
  JavaMail session as an object after the mailer is built: Simple Java Mail's `withProperty`
  turns every value into a string, and JavaMail then silently ignores it (`MailHostPolicyTest`
  proves the guard is used for STARTTLS, SSL and plain SMTP). `billery.mail.allow-private-hosts`
  switches the restriction off for the SaaS test suite only.
- `CredentialCipher` encrypts the company accounts' passwords (AES-256-GCM, random IV, the active
  tenant as authenticated data). The key is outside the database: `BILLERY_SECRETS_KEY`, or in the
  desktop app the file `mail-secrets.key` next to its database (in no backup). Without a key no
  password can be stored; changing the key means entering the passwords again. The API never
  returns a password (`hasPassword` only), and changing server, port, security or login of an
  account with a stored password requires the password again, so whoever may edit the settings
  cannot redirect the stored password to a server of their own.
- `MailMetrics` counts `billery_mails_total{kind=system|company, outcome=sent|failed, reason}`;
  `MailException.Reason` (`auth`, `connect`, `timeout`, `tls`, `rejected`, `refused_host`,
  `other`) is also the German explanation the user sees. Neither carries an address or content.
- `CustomerMailLimit`: SaaS counts the mails to customers per company and 24 hours
  (`saas.provisioning.CustomerMailQuota` in `daily_quota`, default
  `BILLERY_CUSTOMER_MAILS_PER_DAY`, a company's own limit in `tenant.mail_daily_limit` set by the
  operator); self-host has none.

### Sending a document

`DocumentMailService` (`GET` / `POST /api/invoices/{id}/mail`, `DocumentMailController`):

- The package-private `DocumentMailComposer` resolves variables for the dialog and builds the
  outgoing `MailMessage` with its attachments. `DocumentMailService` validates the request,
  claims the daily quota, issues drafts when confirmed, sends the message and records delivery.
- The dialog starts from the company's template for the kind of document (`MailTemplateService`,
  stored in `user_settings` as `mail_<kind>_subject` / `mail_<kind>_text`, defaults in the code),
  with the variables resolved exactly like the PDF's (`TemplateBasedPdfGenerator.resolvePlainText`,
  amounts from `VatCalculator`). For an invoice draft the number variables stay and are filled
  after issuing; the subject and text the user sends are resolved once more. The settings
  (Einstellungen → E-Mail-Versand → E-Mail-Vorlagen) and the send dialog edit subject and text with the
  editor's `VariableTextInput`: placeholders are labelled chips, the stored text keeps `{{name}}`.
- [Text snippets](../reference/variables.md#text-snippets) enabled for mail insert a copy at the
  cursor in the body. Variables in that copy use the same chips and send-time resolution.
  The request contains the edited text and needs no access to the snippet catalog.
- The attachment is `DocumentPdfService.pdf` (the download's PDF, ZUGFeRD for issued invoices with
  complete data); optionally the XRechnung as XML (refused with the missing fields when
  incomplete). File names come from `DocumentFileNames` (`<Typ>_<Nummer>.pdf`,
  `XRechnung_<Nummer>.xml`; a dunning `<Stufe>_<Rechnungsnummer>_<Datum>.pdf`).
- A dunning letter (#70) is sent like any document under its own id: the template is the one of
  its stage (`MailTemplateService.templateFor`, kinds `reminder`, `dunning_1`, `dunning_2`), the
  attachment its frozen letter, no XRechnung. The dispatch is also recorded on the dunned invoice
  (`DUNNING_SENT`, `DocumentHistoryRepository.logDispatch`).
- An invoice draft is issued only when the request confirms it (`issue: true`, the SPA asks with a
  confirmation): issuing is final (GoBD), so a mail that fails afterwards leaves an issued invoice
  that can be sent again, and the error message says so.
- At most 5 recipients (To and CC), plain addresses, no line breaks in the subject; "Kopie an
  mich" is a BCC to the account's own address.
- After the server accepted the mail, `document_history` gets `MAIL_SENT` (recipients, subject,
  account, attachment names, not the text) and a draft offer or cost calculation becomes `SENT`
  through the transition table. A failed delivery writes no history. Mail and database cannot be
  one transaction: a dispatch that went out but could not be recorded answers HTTP 500 with "nicht
  erneut senden", logs an ERROR and counts `billery_mail_dispatch_unrecorded_total` (alert
  `BilleryMailDispatchUnrecorded`); a stop in between shows as a "versendet" log line without
  its "vermerkt" line ([`ops-gotchas.md`](../operations/ops-gotchas.md#mail)). **Known residual
  risk:** when the server accepted the mail but its answer is lost (a timeout after `DATA`), the
  delivery counts as failed (reason `timeout`, a WARN line with the document id), nothing is
  recorded, and the user may send again although the customer has the mail. Accepted: it needs a
  lost answer at exactly that moment, and the log names the document.
- The daily limit is claimed before anything is issued or sent.

### Where mail is triggered

- The SaaS invitations: `TeamController` calls `InvitationMailer` (system account).
- The send dialog of a document (`SendMailModal` in the document view) and the test mail in
  Einstellungen → E-Mail-Versand → Absenderkonten (company accounts).

The `MAIL_*` settings are read once at startup, so changing them requires a restart. An invalid
`MAIL_PORT` or `MAIL_SECURITY` stops the start; an empty `MAIL_PORT` means the usual port of
`MAIL_SECURITY`. Company accounts take effect at once.

## File upload

`api/controller/FileUploadController.java` accepts multipart uploads up
to 2 MB (configured in `application.properties`). Uploaded files land
in `FILES_PATH` (default `./uploads/`, mapped to `/uploads/**` by
`WebConfig`). The frontend uploads logos through
`services/api/uploadService.js` (template editor). The PDF renderer reads
uploaded logos directly from `FILES_PATH`.

The 2 MB cap is tight. If you need larger files, raise both
`spring.servlet.multipart.max-file-size` and
`spring.servlet.multipart.max-request-size`, and check the reverse
proxy in front (nginx, Caddy, etc.) for its own `client_max_body_size`
limit.

## Practical notes for contributors

- The PDF pipeline is the most performance-sensitive path. The
  current code is synchronous (blocks the request thread for the
  duration of the render). For high-volume use, consider moving
  PDF generation to an async job and returning a download URL.
- Block HTML is the only HTML the renderer is guaranteed to like.
  If you embed user-supplied HTML (e.g. the legacy template's
  `html_content`), wrap it in a well-formed XHTML skeleton
  (`<html><head></head><body>...</body></html>`) before passing
  it to Flying Saucer.
- XRechnung is a strict format. Validate the output against the
  KoSIT validator (`scripts/fetch-kosit-validator.sh`) before claiming a new field works.
- The mail subsystem has no retry logic. A failed send returns an
  exception; the SPA surfaces it. If you add retry, keep the
  `MailException` contract so the caller can distinguish
  transient from permanent failures.

## Implementation notes

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

- **Payment account.** `DocumentIban` reads the payment block of the selected
  layout for the draft page, mail and missing-data check. A missing block,
  blank field or `{{ iban }}` uses the company IBAN without extra validation.
  Before assigning a number, `InvoiceLifecycleService` removes spaces and
  uppercases literal IBANs. Apache Commons Validator checks country format
  and check digits. Invalid or conflicting accounts stop issue with
  `invoice.ibanInvalid` or `invoice.ibanConflict`. The chosen seller IBAN in
  `PartySnapshot` supplies the payment line, all `{{iban}}` placeholders,
  customer mail, ZUGFeRD CII and XRechnung UBL. Cancellations and dunning
  letters inherit it. Issued documents keep their existing snapshots even
  when the layout or profile changes. An issued invoice from before the party
  snapshot keeps printing its payment field as entered. Offers and cost
  calculations are never issued: page and mail read their layout. Drafts
  still have no XRechnung.

- **Mail to customers (#13).** Two kinds of SMTP accounts, never mixed: the operator's system account (`MAIL_*`, `SmtpMailProvider`) sends only system mails (invitations); a company sends its documents only through **its own** accounts (`mail_account`, Einstellungen → E-Mail-Versand → Absenderkonten, `MailController`; `CompanyMailSender`), no fallback. Passwords are encrypted by `mail.CredentialCipher` (AES-256-GCM, key `BILLERY_SECRETS_KEY` or the desktop key file, the tenant as AAD), never returned (`hasPassword`), and must be re-entered when server, port, security or login change. `MailHostPolicy` (profile `saas`): only public addresses, ports 25 / 465 / 587 / 2525, encryption, checked on save and by a guarded socket factory at connect time; **the factory is put into the JavaMail session after `buildMailer()`**, because Simple Java Mail's `withProperty` stringifies values and JavaMail then silently ignores them (`MailHostPolicyTest` would turn red). `DocumentMailService` (`GET`/`POST /api/invoices/{id}/mail`): template from `MailTemplateService` (`user_settings` `mail_<kind>_*`), variables via `TemplateBasedPdfGenerator.resolvePlainText`, attachment `DocumentPdfService.pdf` (+ optional XRechnung), an invoice draft only issued with `issue: true` (the SPA confirms), limit claimed first (`CustomerMailLimit`; SaaS `CustomerMailQuota`, `tenant.mail_daily_limit` set by the operator, the app role may update only `status`/`closed_at` of `tenant`), then `MAIL_SENT` in `document_history` and `DRAFT → SENT` for offers / cost calculations; a failed delivery records nothing; sent-but-not-recorded is logged as a pair (`versendet` / `vermerkt`, ERROR + `billery_mail_dispatch_unrecorded_total` when storing fails, `MailNotRecordedException` → 500 "nicht erneut senden"). Managing accounts and templates is `ManagerAccess.requireManager()` (SaaS: owner/admin, TEAM group in `SaasRoleMatrixTest`), sending is WRITE. `billery_mails_total{kind,outcome,reason}` (`MailMetrics`) and the alerts `BillerySystemMailFailing` / `BilleryCompanyMailsFailing` / `BilleryMailDispatchUnrecorded`. SaaS tests reach the fake SMTP server through `billery.mail.allow-private-hosts=true` (`SaasApiTestBase`, never in production). Details: `docs/architecture/document-pipeline.md > Mail subsystem`.

- **PDF pipeline:** Two paths. Block-based: `TemplateBasedPdfGenerator` delegates preparation of `InvoiceTemplate.blocks` JSON to `TemplateBlockPreparation`, walks 8 block types (`header`, `address`, `invoice-meta`, `line-items`, `totals`, `payment`, `notes`, `footer`), resolves **every** `{{variable}}` in every block from one `VariableContext` (unknown placeholders are removed), lays out half-width blocks (`config.width = "half"`) side by side (`layoutBlocks`), renders HTML, runs it through Flying Saucer (xhtmlrenderer) → PDF, page A4 without page margin (`DocumentCss`: `@page` outside `@media print`, which Flying Saucer does not apply; the template's margins are the padding of `.invoice-box`, as in the editor's preview; PDFs before 12.2026 were US Letter with an extra 0.5 in page margin, and issued documents keep that in their stored snapshot). Flying Saucer runs with `RestrictedUserAgent`: it loads only uploads (`/uploads/<name>` read from `FILES_PATH`, host/port ignored), `data:` images and its own classpath stylesheet — never the network or other files (template content is user input). Every PDF is PDF/A-3b: `font-family` always carries the generic family (`genericFontFamily`), and `pdf/EmbeddedFonts` maps the generic families to the embedded Liberation Sans / Serif / Mono (metrics of Helvetica / Times / Courier) by replacing Flying Saucer's built-in families under their names; OpenPDF refuses a font that is not embedded. `document/DocumentPdfService` decides which rendering a document's PDF gets (download and GoBD export) and turns issued invoices / credit notes with complete e-invoice data into **ZUGFeRD** (profile XRECHNUNG: `einvoice/CiiGenerator` + `pdf/FacturXEmbedder`, PDFBox, attachment `xrechnung.xml`). `POST /api/templates/preview` renders an unsaved draft (sample document or `invoiceId`) through the same path for the editor's "PDF-Vorschau". Legacy: the column `InvoiceTemplate.htmlContent` is still written by the editor (and holds a placeholder HTML comment in the SQL seeds) but read by nothing: neither the PDF renderer nor the DOCX/ODT exchange uses it. The block-based path throws an exception if no block template exists for the document type — it does not fall back to the HTML path. The block JSON in the SQL seeds is the same across the four document types except that `header.data.invoiceTitle` (or `seed-meta.data.invoiceTitle` in the PostgreSQL seed) is set to `Rechnung` / `Angebot` / `Kostenberechnung` / `Teilrechnung` respectively. The PostgreSQL seed uses `seed-*` block ids; the H2 seeds use `h2-*` ids. `FINAL_INVOICE` is defined as a `document_type` row but has no `invoice_template` seed.

- **DOCX / ODT** — details in `docs/architecture/document-pipeline.md > Document conversion`. Templates (`POST /api/templates/{id}/export`) and documents (`GET /api/invoices/{id}/export`) are laid out by Flying Saucer as for the PDF and written by `template/export` (`LayoutReader` → `DocxWriter` / `OdtWriter`); a template's text fields become bookmarks and the template rides along in custom properties, so `POST /api/documents/import` (stores nothing) gives the template back with the edited texts (`TemplateImport`); any other file comes back as sections for the start dialog. A new text field of a block is exported and imported automatically (the SPA sends the registry's text fields). Import is in the start dialog of "Neue Vorlage", the template export on each template card, the document export in the "Mehr" menu of a document. **Hostile XML:** `checkXmlParts` refuses any XML part with a `DOCTYPE` (OOXML / ODF never use one) and nesting beyond 100 before POI or odfdom read the file; `DocumentImportXmlAttackTest` proves that and that the libraries alone resolve nothing either (run it after every POI / odfdom update).

- **Dunning letters (#70)** render like any document of their type (template of type 7, `Standardmahnung` seeded), but through `pdf/DunningRendering`: before rendering, the dunning variables (`{{mahnstufe}}`, `{{mahnbetrag}}`, …) are resolved in the template's block JSON (JSON-escaped; the generator HTML-escapes as usual) and the document is replaced by a copy that carries the dunned invoice's number, so the number, `{{rechnungsnummer}}`, `{{verwendungszweck}}` and the PDF title name the invoice to pay. `{{betrag}}` means open amount plus the fees of this and the earlier letters. The letter text is resolved once when the dunning is created (`DunningService`) and stored in `notes`; the snapshot is frozen then and `DocumentPdfService` serves it (`DocumentType.isFrozenOnceIssued`). The editor's exact preview of a dunning template without a document uses sample values (`DunningRendering.withSampleValues`).

- **Payment terms (BT-20).** Both generators use `PaymentTerms.bt20`. For invoices with Skonto, BR-DE-18 requires a line break after the final `#` of the Skonto line. Preserve it in UBL `cbc:Note` and CII `ram:Description`. The PDF shows Skonto only through the variables in the selected template. Payments are still recorded against the full gross amount: when a customer deducts Skonto, the remainder stays open.
- **XRechnung:** `einvoice/XRechnungGenerator` writes XRechnung 3.0 UBL (`ubl:Invoice` 380, `ubl:CreditNote` 381 with `BillingReference`) and is **pure** — `EInvoiceService` loads the data and serves `GET /api/invoices/{id}/xrechnung` (409 listing missing master data) and `/xrechnung/check`. Issued documents use the seller/buyer frozen in `invoice.party_snapshot` at issue (`PartySnapshot`), not live `Customer`/`Owner`. It does not consult the block template. Sub-items are flattened into separate lines; `CUSTOM` notes become the line note of the line above. Seller and buyer are assumed to be in Germany (no country field). `CiiGenerator` writes the same XRechnung in CII syntax for the ZUGFeRD PDF (same data, rules and required fields; `ZugferdTest` compares the attached XML with the UBL in 39 business terms and with the text on the page, so a new field goes into both generators and `ZugferdTest.FIELDS`). Any generator change must keep `VatAndEInvoiceTest#generatedXRechnungsPassTheKositValidator` and `ZugferdTest` green (the `xrechnung` job also validates the attached XMLs with KoSIT and the PDFs with veraPDF) — it runs in the `xrechnung` CI job against the KoSIT validator fetched by `scripts/fetch-kosit-validator.sh` (`XRECHNUNG_VALIDATOR_DIR`).

- **GoBD export:** `GET /api/export/gobd?from&to&documents` (`ExportController` → `GobdExportService`) returns a ZIP of CSV tables + GDPdU `index.xml` (`GobdIndex`, whose column lists must match the CSV headers, and which must stay valid against the GDPdU DTD in `src/test/resources/gdpdu/` — `GobdExportTest` checks both) + PDFs/XRechnungs. The ZIP is **streamed** into the response on the request thread (never an async `StreamingResponseBody`: the SaaS tenant of the connections is bound to the thread): `prepare()` checks everything before the first byte and takes the slot (`configureLimits`, `export.*` properties, defaults in `docs/reference/env-vars.md`): the period is selected in SQL (`InvoiceRepository.findByInvoiceDateBetween`, never `findAll()`), too long a period / too many documents throw `ExportLimitException` (HTTP 413), a busy slot throws `ExportBusyException` (429 + `Retry-After`); the `PreparedExport` holds the slot until it is closed. **One snapshot:** `prepare()` opens a read-only `REPEATABLE READ` transaction (timeout = the time limit, so every query carries the remaining time) that every query and PDF of the export reads from, so `belege.csv` sums and `zahlungen.csv` rows never disagree; prepare, write and close on the same thread. **One export per tenant across instances** (while it is produced; the download of the finished ZIP no longer holds the lock): inside that transaction `ExportLockRepository.tryLockForExport` takes `pg_try_advisory_xact_lock(0x62696C6C, tenant)` (released with the transaction; H2 = single desktop instance, always true), refused with 429 like a busy slot. **Slow clients:** `writeTo` hands the bytes through `ExportSender` (bounded queue, at most 384 KiB in flight, a virtual sender thread does the blocking writes), ends the snapshot as soon as the ZIP is produced and gives up at the deadline, so a client that stops reading holds neither connection, snapshot, lock nor slot past the limit (only its request thread, which the reverse proxy's absolute write timeout releases: both Caddyfiles set `write 35m`, keep it above the export limit; Tomcat's own write timeout restarts with every byte); `close()` frees those first and only then waits for the sender (only after it the response stream is free). `EXPORT_MAX_OUTPUT_BYTES` (default 1 GiB: bandwidth and the SPA's download blob) and `EXPORT_MAX_DURATION_MINUTES` (default 30, transfer included) are checked while streaming and break the export off. Slots: `EXPORT_MAX_CONCURRENT` (default 2) per instance and at most one per tenant (`CurrentTenant`, plus the advisory lock across instances), because a streaming export holds its slot during the download. `writeTo` writes the tables in chunks of 500 documents with batch queries and one document's files at a time; never collect the ZIP or a whole table in memory again. A document whose PDF cannot be rendered breaks the export off (never skipped: a ZIP that lacks one document's file would look complete); a query after the deadline (`TransactionTimedOutException`) is reported as the time limit (`ExportLimitException`). A failure after the first byte leaves the ZIP **without its central directory** (`CuttableStream`), so a cut-off export never opens as a seemingly complete archive (the export must stay complete); the SPA refuses to save a download without the end record (`isCompleteZip`). The SPA shows refusals because the axios interceptor reads the message out of the blob error body. The German process documentation for the business lives in `docs/operations/verfahrensdokumentation.md`.

**Next:** For extension recipes (adding blocks, variables,
entities, API endpoints, document types) see
[`../guides/extending.md`](../guides/extending.md). For deployment
(Docker, env vars, single-binary) see
[`../operations/deployment.md`](../operations/deployment.md). The
[docs index](../README.md) maps the full set of topics.
