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
| 4 | `PARTED_INVOICE` | `PartedInvoiceStrategy` | Advance or partial invoice linked to an accepted offer by `parent_invoice_id`. |
| 5 | `FINAL_INVOICE` | `FinalInvoiceStrategy` | Final invoice that closes a parted-invoice series. Same transitions as `INVOICE`. |
| 6 | `CREDIT_NOTE` | `CreditNoteStrategy` | Stornorechnung. Created already issued by cancelling an invoice; no transitions, cannot be created, edited, copied or deleted by hand. |
| 7 | `DUNNING` | `DunningStrategy` | Zahlungserinnerung / 1. / 2. Mahnung (#70). See [Dunning letters](#dunning-letters). |

`DocumentStrategyRegistry.getStrategy(id)` returns the strategy for
the type or falls back to `InvoiceStrategy` (id 1) for unknown
ids. `InvoiceController.updateInvoiceStatus` checks the strategy before
applying a requested status change.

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
- **Only drafts can be edited in place.** `PUT /api/invoices/{id}` checks the stored status under
  the row lock. Once an offer or cost calculation leaves draft, PUT returns 409 and preserves
  its lines, rendered snapshot and history. Use `PATCH /api/invoices/{id}/status` for status changes.
  A field missing from the PUT body keeps its stored value. `null` clears an optional date
  (`dueDate`, `offerValidUntil`, `workStartDate`, `workEndDate`; `api/dto/DocumentUpdate`), in the
  column that fits the type; the required `invoiceDate` is kept.
- **Revising an offer is one server step.** For any content change to a sent, accepted or rejected
  offer or cost calculation, even a price change on one line, `POST /api/invoices/{id}/revise` with the
  edited document (`document/DocumentRevision`, called by `DocumentModal`) makes it the next
  version (`AN-2026-007/2`, a draft) and cancels the edited one, in one transaction with its row
  locked. A draft is edited in place; invoices are not versioned (409). Before 12.2026 the editor
  cancelled first and created second, so a failing second request left a cancelled offer without a
  new version (`DocumentRevisionTest`). A repeated request finds the edited one cancelled (409).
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

## Progress billing

Open an accepted offer in the document list and choose **In Etappen abrechnen**.
The original conversion to a single invoice remains available until the first stage.
The offer shows the agreed net, unbilled net (including draft reservations), actual
gross payments, and links to the stages. Open a stage to issue, pay, cancel or
delete a draft. Return to the offer with **Zur Abrechnung im Angebot**.

- An **Abschlagsrechnung** requests a net amount or a percentage of the original
  offer net. The amount is split proportionally over the remaining VAT bases.
  Every installment rounds VAT by rate, independently.
- A **Teilrechnung** bills separately completed work. Select whole top-level lines
  including their subordinate lines. These services leave the scope of the final
  invoice even if the customer still owes money on them. Use the final invoice
  for the last remaining work.
- A **Schlussrechnung** shows the remaining scope at full value, the paid advances
  with their individual taxes, and the balance. Deselect work that was dropped
  and add priced extras with a description and VAT rate. Check the draft before
  issuing. Recreate it from the offer to make changes.

For example, on a €1,000 net offer at 19%, invoice a 20% advance (€238 gross) and
a completed €100 net line separately (€119 gross). Once the advance is paid,
add €50 net for extra work. The final shows €950 net plus €180.50 VAT less €238
received. Its new receivable is €892.50. The three invoices sum to €1,249.50 gross.

### Limits

One accepted, current offer per job. Separate stages have their own issue and
service dates. No fractional quantities within a partial line, negative extras,
overpayments or cross-rate offsets. Only one draft per job. Settle or cancel
open advances before settlement, and record refunds of cancelled documents
by reversing the corresponding payments. A final draft freezes the deductions.
Delete it or cancel the issued final before correcting previous stages. A fully
prepaid final closes as paid without adding a payment.

### Implementation notes

`GET /api/invoices/{id}/billing?page=0` returns the offer account and twenty
stages per page. POST the same resource with the revision and a fresh request
UUID. Retry a lost response with the same UUID. The offer row lock serialises
creation against edits, conversion, payments and cancellation. The final closes
the offer on issue. Cancelling it reopens the offer. Archived invoices still count.

V12 and the H2 upgrade add nullable `invoice.billing_snapshot`. It stores the
kind, request key, one-based offer positions, the German statement and rounded
advance groups. The existing tenant-scoped `parent_invoice_id` points to the
offer. Company transfer remaps this key and preserves position order. Existing
documents have no snapshot. Series documents share the configured invoice
layout and override its title. Type 4 and 5 keep their own number series.

The stored header net and `VatCalculator.receivable` represent only the newly
billed amount. Statistics, payments, reminders, customer balances and the GoBD
document CSV use this amount. Final invoice line items retain the full scope
before advance deduction. The PDF and XML carry the reconciliation, including
the original statement on a credit note.

## Job costing

Open **Nachkalkulation** on an accepted or converted offer or a converted cost
calculation. The open document supplies the planned quantities and net amounts.
A cost calculation follows its converted offer through to the invoices, so you
can compare the same work with either baseline. The difference is invoiced net
minus planned net. A positive difference means more was billed than planned.

The dashboard lists each job once, using the offer when available. Choose the
period containing the **latest valid invoice date**. Expand a row to see the
whole job, including earlier stages. Issued invoices count regardless of payment
or archive status. Drafts, cancelled invoices and their reversals are excluded.

Advances appear separately until the final invoice replaces them with the actual
work. In the example above, the interim amount is €300. After settlement the
partial and final lines total €1,050, or €50 above plan. Cancelling the final
invoice restores the interim view.

The item margin estimates the invoiced net for articles less their billed
quantities times the **current** catalogue purchase prices. Changes to these
prices also affect earlier jobs. Missing articles, prices of zero or less,
and differing units leave the affected margin and the aggregate margin blank.
Known line margins remain visible. Jobs without articles have no item margin.
Labour, time tracking and actual costs from supplier invoices are outside this
comparison.

### Implementation notes

- `GET /api/invoices/{id}/post-calculation` returns the comparison with lines,
  HTTP 204 without issued invoices, or 404 for an unknown document.
- `GET /api/invoices/post-calculations?from=2026-01-01&to=2026-01-31&page=0&size=5`
  returns summaries with inclusive dates, newest first, and a `hasMore` flag.
- Stages preserve the original offer positions. Regular conversions recreate
  line IDs, so the comparison matches siblings by type, unit and catalogue ID
  (name for free entries), in order of occurrence. A renamed free entry or a
  change of unit can therefore appear as a removal and an addition.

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
