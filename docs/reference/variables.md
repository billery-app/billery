# Template Variables

> **Audience:** template authors and contributors.
> **Scope:** the `{{variable}}` registry used by the block-based
> editor and the per-block data fields the user can bind variables into.
> For the block data fields themselves see
> [`block-types.md`](./block-types.md). For the render pipeline see
> [`../architecture/template-system.md`](../architecture/template-system.md).

Source of truth for the block path:
`frontend/src/utils/template/variableRegistry.ts`
(`VARIABLE_REGISTRY`, `CATEGORY_LABELS`, chip labels, aliases,
`getPickerGroups`, `isKnownVariable`) and, for what the PDF prints,
`TemplateVariables.replace`.

> **One registry.** The editor, the PDF, the seed block JSON
> (`V1__baseline.sql`, `scheme-h2.sql`) and the DOCX/ODT exchange all use
> these lowercase German names. The former uppercase aliases
> (`OWNER_COMPANY`, …, `templateVariables.js` and
> `/api/documents/variables/*`) were removed; an imported file keeps its
> `{{variables}}` as written, and unknown ones show up in the editor's
> validation.

---

## Text snippets

Under **Settings → Document templates → Text snippets** (`/settings/snippets`), give a snippet a name,
write its text and select at least one place where it should appear. Use the
variable picker or type a name such as `{{kunde}}`. Saving rejects unknown
or incomplete placeholders. The aliases listed below also work.

**Insert snippet** replaces the selection or inserts at the cursor.
Document notes, line descriptions and free-text lines use the values shown
in the picker, including unsaved edits. A draft invoice has the number
`ENTWURF`. Unavailable fields are empty. Check the preview before inserting
because the copied text stays the same when the document gets its number
or a total changes.

In the mail body the placeholders stay editable as chips. The regular mail
renderer fills them when sending, including a newly issued invoice number.
Editing or deleting a snippet leaves all copies and issued snapshots intact.

## Block-based variables (`variableRegistry.ts`)

These are the variables the editor's picker offers (`getPickerGroups`).
**Every variable works in every block** — the PDF renderer resolves
all of them in every text field (`TemplateVariables.VariableContext`).
In the editor they appear as chips with the chip label below; the
stored value is the `{{name}}` form.

### Ihre Firma (`Company`, from the company data)

On a credit note, company and customer variables show the data of the cancelled invoice (its
party snapshot, #121), not today's.

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `firma` | Firmenname | company name |
| `adresse` | Firmenadresse | `Straße Nr., PLZ Ort` (without the number when it is 0) |
| `telefon` | Firmentelefon | phone |
| `email` | Firmen-E-Mail | e-mail |
| `website` | Website | URL |
| `ust_id` | USt-IdNr. | tax ID |

### Kunde (`Client`)

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `kunde` | Kundenname | the company name of a company customer, `Vorname Nachname` of a person (#119) |
| `kunde_ansprechpartner` | Kunde: Ansprechpartner | `Vorname Nachname` of a company's contact person; empty for a person or a company without one |
| `kunde_strasse` | Kunde: Straße | `Straße Nr.` (abweichende Rechnungsadresse, falls beim Kunden gepflegt, #142); without the number when it is 0 (none, e.g. a P.O. box) |
| `kunde_plz_ort` | Kunde: PLZ/Ort | `PLZ Ort` (abweichende Rechnungsadresse, falls beim Kunden gepflegt, #142) |
| `kunde_email` | Kunde: E-Mail | e-mail |
| `kunde_telefon` | Kunde: Telefon | phone |

### Dokument (`Invoice`)

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `rechnungsnummer` | Rechnungsnummer | document number (`ENTWURF` for drafts) |
| `rechnungsdatum` | Rechnungsdatum | `TT.MM.JJJJ` |
| `faelligkeitsdatum` | Fälligkeitsdatum | `TT.MM.JJJJ`; empty for an offer or a cost calculation |
| `gueltig_bis` | Gültig bis | an offer's validity, `TT.MM.JJJJ`; empty for any other document (Prüfbericht F5) |
| `leistungsdatum` | Leistungsdatum | start of the service period |
| `leistungszeitraum` | Leistungszeitraum | `TT.MM.JJJJ – TT.MM.JJJJ`; in the line texts of a recurring invoice it is replaced by each draft's period ([`recurring-invoices.md`](../architecture/recurring-invoices.md)) |
| `notizen` | Notizen | the document's notes |
| `kleinunternehmer_hinweis` | Kleinunternehmer-Hinweis | § 19 UStG note for small businesses, else empty |

### Beträge (`Totals`)

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `netto` | Netto | `1.234,56 €` |
| `steuersatz` | MwSt.-Satz | the document's default rate (`19,0`); with mixed rates use the totals block |
| `steuer` | MwSt.-Betrag | sum of all rate groups |
| `betrag` | Gesamtbetrag | gross amount |
| `rabatt` | Rabatt | `0,00 €` |
| `waehrung` | Währung | `EUR` |

### Zahlung (`Payment`)

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `iban` | IBAN | the company's IBAN |
| `verwendungszweck` | Verwendungszweck | the document number |
| `skonto_prozent` | Skonto (%) | the document's cash-discount percentage (#142, e.g. `2` or `2,5`), frozen on issue from customer or company default (empty when the customer disables Skonto or none is set; no fallback) |
| `skonto_tage` | Skonto-Tage | the cash-discount period in days (#142, e.g. `10`); empty without Skonto |
| `skonto_frist` | Skonto-Frist | cash-discount deadline (`rechnungsdatum` + `skonto_tage`, `TT.MM.JJJJ`, #142); empty without Skonto |
| `skonto_hinweis` | Skonto-Hinweis | complete German sentence (`Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto.`, deadline from `skonto_frist`, percent from `skonto_prozent`, #142); empty without effective Skonto or without a deadline |

Prefer `{{skonto_hinweis}}` in templates over a fixed sentence built from
`{{skonto_prozent}}`, `{{skonto_tage}}` and `{{skonto_frist}}`: like
`{{kleinunternehmer_hinweis}}`, `{{skonto_hinweis}}` expands to empty text
when no Skonto applies, whereas a fixed line with the three single variables
prints an incomplete sentence without Skonto. The three single variables
remain available for custom wording or tabular layouts.

Skonto is printed on the PDF **only** where a template places these variables
(never appended outside the template). In XRechnung and ZUGFeRD (BT-20), an
issued invoice with Skonto carries `#SKONTO#TAGE=…#PROZENT=…#` regardless of
whether the template includes the variables; credit notes never carry Skonto.
Payments are recorded against the full gross amount: when a customer deducts
Skonto, the remainder stays open.

`bank_name` and `bic` are still accepted (older templates) but not
offered: the company data has no bank name or BIC, so they always print
empty.

### Mahnung (`Dunning`, #70)

Filled on payment reminders and dunning letters only
(`pdf/DunningRendering`); on any other document they are unknown and
removed like a misspelled variable.

| Variable | Chip label | PDF value |
|----------|------------|-----------|
| `mahnstufe` | Mahnstufe | `Zahlungserinnerung`, `1. Mahnung` or `2. Mahnung` |
| `offener_betrag` | Offener Betrag | the invoice's open amount when the dunning was created |
| `mahngebuehr` | Mahngebühr | the fee of this letter |
| `bisherige_mahngebuehren` | Bisherige Mahngebühren | the fees of the earlier letters of the same invoice (`0,00 €` on the first) |
| `mahnbetrag` | Mahnbetrag (offen + alle Gebühren) | open amount plus earlier fees plus this fee |
| `bezug_rechnungsnummer` | Gemahnte Rechnungsnummer | number of the dunned invoice |
| `bezug_rechnungsdatum` | Datum der gemahnten Rechnung | `TT.MM.JJJJ` |
| `bezug_faelligkeitsdatum` | Ursprüngliche Fälligkeit | the invoice's original due date |

On a dunning the general variables mean: `rechnungsnummer` and
`verwendungszweck` the dunned invoice's number (a dunning has none of
its own), `rechnungsdatum` the date of the letter, `faelligkeitsdatum`
the new payment deadline, `notizen` the letter text, and `betrag` /
`gross_amount` the amount asked for (`mahnbetrag`).

### Accepted aliases

The renderer also resolves English aliases (`company_name`,
`client_name`, `invoice_number`, `net_amount`, `notes`, …; full list in
`variableRegistry.ts > ALIASES`). The editor treats them as known
variables and shows the German chip label.

---

## Preview values

The editor preview resolves variables from a preview context
(`utils/template/previewData.ts`): the sample document (`SAMPLE_DATA` in
`utils/template/templatePreview.js`, e.g. `Musterfirma GmbH`, `RE-2025-001`),
overridden by the company data when it is configured (empty company
fields stay empty, like in the PDF), overridden by the real document in
the per-document editor. Values are formatted like the PDF (German
dates, `1.234,56 €`). The picker shows each variable's preview value.

---

## Substitution rules

- **Spaces inside the braces are ignored** — `{{ firma }}` is
  `{{firma}}` (both renderers).
- **Unknown variables** — the editor keeps them visible in the
  preview, shows them as red chips and lists a warning
  (`blockValidation.ts`); the PDF renderer **removes** them, so a typo
  never reaches a customer.
- **Escaping** — the resolved text is HTML-escaped before it is put
  into the block markup (`escapeBlockData` in the editor,
  `TemplateVariables.substitute` in Java).
- Editor: `utils/template/renderBlockPreview.js` resolves the variables of a
  block's `data` with `resolveVariableText` before calling the block's
  `render(data, config, ctx)`; the stored block is not changed.
- PDF: `TemplateVariables.replace(text, VariableContext)`.
