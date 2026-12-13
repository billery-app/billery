# Document Types

> **Audience:** contributors working on the document model or adding
> a new document type.
> **Scope:** the seven document types the system supports, their
> IDs, the `DocumentTypeStrategy` that owns the status transition
> rules, and the template seed rows.
> For the runtime data flow see
> [`../architecture/data-model.md`](../architecture/data-model.md)
> and [`../architecture/backend.md`](../architecture/backend.md).

Source of truth: `V1__baseline.sql` and `V7__dunning.sql` (lookup tables),
`backend/src/main/java/de/billery/document/`
(strategy package), and
`frontend/src/data/documentTypes.ts` (frontend
labels).

## Lookup table

```sql
INSERT INTO document_type (id, name) VALUES
    (1, 'INVOICE'),
    (2, 'OFFER'),
    (3, 'COST_CALCULATION'),
    (4, 'PARTED_INVOICE'),
    (5, 'FINAL_INVOICE'),
    (6, 'CREDIT_NOTE'),
    (7, 'DUNNING')          -- V7__dunning.sql (#70)
ON CONFLICT DO NOTHING;
```

```sql
INSERT INTO document_status (id, name) VALUES
    (1, 'DRAFT'),
    (2, 'SENT'),
    (3, 'ACCEPTED'),
    (4, 'REJECTED'),
    (5, 'CONVERTED'),
    (6, 'PAID'),
    (8, 'CANCELLED'),
    (9, 'PARTIALLY_PAID')
ON CONFLICT DO NOTHING;
```

Note: id=7 was formerly `OVERDUE` and has been removed. "Overdue" is now
a derived property of `(SENT, past due_date, no paid_date)` — see
`frontend/src/utils/documents/documentStatus.ts#isInvoiceOverdue`. The id 7 (the
former stored "overdue") is not used again.

The IDs are fixed. Renumbering requires a data migration and a
frontend change. Frontend labels are in
`frontend/src/data/documentTypes.ts`.

## Strategy package

Each document type has a `DocumentTypeStrategy` implementation that
encodes the **legal status transitions** for that type. Strategies
are registered in
`backend/src/main/java/de/billery/document/DocumentStrategyRegistry.java`
and looked up by `documentTypeId`.

| `documentTypeId` | Name | Strategy class | What it covers |
|-----------------|------|---------------|----------------|
| 1 | `INVOICE` | `InvoiceStrategy` | Regular invoice. Requested transitions: `DRAFT → SENT` (issue), `SENT/PARTIALLY_PAID → PAID` (record open amount), `SENT/PARTIALLY_PAID/PAID → CANCELLED` (credit note). |
| 2 | `OFFER` | `OfferStrategy` | Offer / quote. Lifecycle: see [Offer and cost calculation lifecycle](#offer-and-cost-calculation-lifecycle). |
| 3 | `COST_CALCULATION` | `CostCalculationStrategy` | Cost calculation. Same lifecycle as the offer (`CostCalculationStrategy` reuses `OfferStrategy.TRANSITIONS`); convertible to an invoice. |
| 4 | `PARTED_INVOICE` | `PartedInvoiceStrategy` | Parted invoice (advance / partial payments). Linked via `invoice.period_id` to the `invoice_period` table. |
| 5 | `FINAL_INVOICE` | `FinalInvoiceStrategy` | Final invoice that closes a parted-invoice series. Same transitions as `INVOICE`. |

**Parted and final invoices are not a complete flow yet** (Prüfbericht F6, decided 12.2026: the
README promises only what is built). Types 4 and 5 have their data model, strategies and template
seeds, but no code assigns a parted invoice to a series (`invoice_period` is read only by the
company export), credits it on the final invoice or closes a series exactly once; the invoice list
(types 1 and 6) and the search (types 1–3) do not show them. Building the series is a feature of
its own.
| 6 | `CREDIT_NOTE` | `CreditNoteStrategy` | Stornorechnung. Created already issued by cancelling an invoice; no transitions, cannot be created, edited, copied or deleted by hand. |
| 7 | `DUNNING` | `DunningStrategy` | Zahlungserinnerung / 1. / 2. Mahnung (#70). See [Dunning letters](#dunning-letters). |

`DocumentStrategyRegistry.getStrategy(id)` returns the strategy for
the type or falls back to `InvoiceStrategy` (id 1) for unknown
ids. `DocumentService` consults the strategy before persisting a
status change.

## Offer and cost calculation lifecycle

| From | Can move to |
|------|-------------|
| `DRAFT` | `SENT`, `ACCEPTED` (customer agrees at once), `CANCELLED` |
| `SENT` | `ACCEPTED`, `REJECTED`, `CANCELLED` |
| `REJECTED` | `ACCEPTED` (customer changes their mind), `CANCELLED` |
| `ACCEPTED` | `CONVERTED`, `CANCELLED` |
| `CONVERTED`, `CANCELLED` | final |

- **`SENT` means "sent to the customer, waiting for the answer"** and is what the list filters on.
  It is set by hand or by sending the document by mail ("Per E-Mail" in the document view,
  `DocumentMailService`): the dispatch performs `DRAFT → SENT` and writes a `MAIL_SENT` history
  entry (recipients, subject, account, attachments); sending again leaves the status and only adds
  an entry.
- **One deadline per type** (`document/DocumentDeadline`, `deadlineKind` in `data/documentTypes.ts`,
  Prüfbericht F5): an offer has its validity, `offer_valid_until` ("Gültig bis" in editor, lists,
  search, view and PDF, variable `{{gueltig_bis}}`); a cost calculation is a non-binding estimate
  and has no deadline; every other document has its payment deadline `due_date` ("Fällig am").
  The server stores only the one that fits the type, whatever the client sends; the editor has one
  date field and sends it as both. "Abgelaufen" means a validity before today on an offer that is
  not accepted, rejected, converted or cancelled (`InvoiceListQuery`, `isOfferExpired`). Offers
  stored before 0.5 had the date in `due_date`; V11 (and on the desktop
  `DatabaseMigration.copyOfferValidity`) copied it, `due_date` of an offer is no longer read.
- **Setting the status a document already has is a no-op** (`200`, no history entry), so a double
  click on "Angenommen" is harmless.
- **A refused change answers HTTP 400 with a JSON `message`** that names both statuses and the
  possible targets (`InvalidStatusChangeException`, mapped in `ApiExceptionHandler`; code
  `status.changeRefused` / `status.changeFinal`, the status names as nested messages, #15). Invoice types
  keep their plain `400`.
- **`CONVERTED` is never a plain button.** Converting is one server step, `POST /api/invoices/{id}/convert`
  `{invoiceDate, dueDate}` (`document/OfferConversion`, called by `utils/documents/documentConversion.ts`): an
  accepted offer becomes an invoice draft, a cost calculation an offer. In one transaction with the source row
  locked, the draft is copied (`DocumentCopier.copy(source, copy, targetType)`: customer, items, service period,
  notes, **tax treatment and exemption reason**; the per-document template and the offer-only fields stay
  behind), the source becomes `CONVERTED` with `convertedToInvoiceId` and a history entry. A repeated or
  parallel request (lost answer, double click) gets the same draft back (`OfferConversionTest`). Before
  12.2026 the SPA did this in two calls and dropped the tax treatment (Prüfbericht F1 / F2).
- **One table, two readers.** `backend/src/test/resources/status-parity/transitions.json` is read by
  `OfferStatusTransitionsTest` (Java) and by `useDocumentType.spec.js` (SPA, against
  `OFFER_TRANSITIONS` in `utils/documents/documentStatus.ts`). Changing the lifecycle means changing the
  strategy, `OFFER_TRANSITIONS` and that file together; either test fails otherwise.

## Strategy base class

`BaseDocumentTypeStrategy` carries the common transition-table
logic. A concrete strategy declares a `static int[][] TRANSITIONS`
table (e.g. `{{1, 2}, {2, 6}, {9, 6}, {2, 8}, {9, 8}, {6, 8}}` for
`InvoiceStrategy`) and the base class exposes `isValidTransition`
and `getAvailableStatuses` based on the table. Add a new
transition by editing the array.

## Template seeds

`V1__baseline.sql` seeds four default templates, one per
document type that has a renderable default. The `FINAL_INVOICE`
type (id 5) has **no** seed template — it is created only when a
parted-invoice series is closed.

| `documentTypeId` | Seed template name |
|-----------------|---------------------|
| 1 | `Standardrechnung` |
| 2 | `Standardangebot` |
| 3 | `Standardkostenberechnung` |
| 4 | `Standardteilrechnung` |
| 5 | (none) |
| 6 | (none — a Stornorechnung renders with the template of the invoice it cancels) |
| 7 | `Standardmahnung` (`V7__dunning.sql`, both `scheme-h2.sql`, `DatabaseMigration.addDunning`; one per tenant) |

Each seed of types 1–4 carries the same block-JSON shape (header → two
addresses → invoice-meta → line-items → totals → payment → footer). The
dunning seed has no lines or totals: header → two addresses →
invoice-meta (title `{{mahnstufe}}`) → notes (`{{notizen}}`, the letter)
→ notes (open amount, earlier fees, fee, amount to pay) → payment → footer. Its block
JSON is the constant `DatabaseMigration.DUNNING_TEMPLATE_BLOCKS`;
`DunningSchemaTest` checks that the four copies are identical.

## Dunning letters

A dunning (#70) is an `invoice` row of type 7 that refers to the overdue
invoice it reminds of (`dunned_invoice_id`), with its stage
(`dunning_stage`: 0 Zahlungserinnerung, 1, 2), the fee printed on it
(`dunning_fee`) and the invoice's open amount when it was created
(`dunning_open_amount`).

- **Created from an overdue invoice only**, by a click
  (`POST /api/invoices/{id}/dunnings`, `DunningService`), never
  automatically. The invoice must be an issued invoice type, `SENT` or
  `PARTIALLY_PAID`, past its due date (the `overdue` rule); the stage must
  be higher than any stage the invoice already has (a stage may be
  skipped). A unique index allows one dunning per stage and invoice.
- **Issued and frozen at once**, like a credit note: status `SENT`, the
  letter text resolved and stored as printed, parties and rendered HTML
  frozen. It is never edited, copied, deleted, paid or cancelled
  (`DerivedDocuments`, `DocumentType.isFrozenOnceIssued`).
- **No number of its own** (no prefix, no number series). It prints the
  dunned invoice's number; its PDF is named
  `<Stufe>_<Rechnungsnummer>_<Datum>.pdf` (`DocumentFileNames`).
- **Fees add up.** Each letter has its own fee; a later letter asks for
  the fees of the earlier ones again (`{{bisherige_mahngebuehren}}`,
  included in `{{mahnbetrag}}`). The sum is read from the lower stages
  (`DunningRepository`), not stored: they are frozen and never deleted.
- **No bookkeeping record**: not in `isInvoice` / `isBookkeepingRecord`,
  so no payments, statistics, XRechnung/ZUGFeRD or GoBD export row. The
  fees never change the invoice; payments are still recorded on the
  invoice.
- **Never listed as a document of its own.** `InvoiceListQuery`, the
  search and the year list exclude type 7; the invoice carries its stage
  (`InvoiceDto.dunning`) and the view lists its dunnings.
- **History on both documents**: `CREATED` on the dunning and
  `DUNNING_CREATED` on the invoice; a dispatch by mail writes `MAIL_SENT`
  on the dunning and `DUNNING_SENT` on the invoice.
See [`../architecture/template-system.md`](../architecture/template-system.md)
for the block-JSON contract and
[`../guides/extending.md`](../guides/extending.md)
for how to add a new type.

## Adding a new document type

A type derived from another document without a number of its own (like
the dunning, type 7) also has to stay out of every list
(`InvoiceListQuery`, search, years), get a file name
(`DocumentFileNames`) and be refused by the by-hand paths
(`DerivedDocuments`).

1. **A new Flyway migration** (`db/migration/V<next>__...sql`) and both
   `scheme-h2.sql` files — add a new `INSERT INTO document_type (id, name)
   VALUES (...)` row with an unused id.
2. **`backend/src/main/java/de/billery/document/`** —
   create a new `XxxStrategy` class extending
   `BaseDocumentTypeStrategy`, define its `TRANSITIONS` table, and
   register it in `DocumentStrategyRegistry`'s constructor.
3. **`frontend/src/data/documentTypes.ts`** — add
   the new type's label / icon to the frontend lookup.
4. **Optional** — add a seed template in the same migration (id, name,
   `html_content = '<!-- placeholder -->'`, `is_default = 1`,
   default block JSON).
