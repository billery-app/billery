# Recurring invoices

> **Scope:** the series of #71. A plan repeats an invoice every month, quarter or year as a
> **draft**. Billery never issues or sends such a draft by itself; the user does both with one
> click per draft, as for any other invoice.

## What the user sees

- **Set up:** in the view of an invoice (any invoice type, draft or issued; not a credit note),
  "Mehr" → "Als Serie einrichten" (`RecurringPlanModal.vue`). The user chooses an interval
  (monthly, quarterly, yearly), the date of the first draft and an optional last date. The first
  date is preset to one interval after the invoice, or today if that day has passed.
- **Manage:** Einstellungen → Wiederkehrende Rechnungen → Zeitpläne verwalten (`RecurringSettings.vue`) lists every plan
  with its source invoice, customer, interval, next date, end and state. From there the user can
  change the interval or the end, pause or resume a plan, or delete it. In SaaS a reader only sees
  the list.
- **Notice:** when plans have created drafts nobody has looked at yet, a banner under the
  navigation says so (`RecurringDraftsBanner.vue`, "3 neue Rechnungsentwürfe aus Serien"). It links
  to the invoice drafts and can be dismissed; both mark the drafts as seen
  (`POST /api/recurring-plans/seen`). Readers do not see it.

## A period's draft

On each date `d` of a plan the source invoice is copied into a draft (`DocumentCopier`, the same
copy as "Duplizieren"):

- **Dates:** document date `d`; service period `d` to the day before the next date; due date `d`
  plus the source's payment term (due date minus document date). If the source has no due date,
  the draft has none either.
- **Placeholder:** `{{leistungszeitraum}}` (spaces inside the braces allowed) in a line's name or
  description is replaced by the period, written as the PDF writes it
  (`01.01.2027 – 31.01.2027`; `ServicePeriod`). The source keeps the placeholder. Line texts are
  not template variables otherwise, so this replacement is the only way a period gets into a line,
  and the XRechnung carries the same text.
- **Everything else** is copied as "Duplizieren" copies it: customer, lines with their rates, the
  per-document template, notes, and the tax treatment a new draft gets today. The draft gets no
  number until it is issued.
- **History:** the draft's `CREATED` entry says `Aus Serie (monatlich) von RE-2026-007`.

**Dates step from the start,** not from the previous date. A plan starting on 31 January returns
to the 31st after February: 31 Jan, 28 Feb, 31 Mar (`RecurringPlan.after`).

## When drafts are created

The decision of #71 is a **background job**:

- **Self-host and desktop:** `RecurringInvoiceJob` (`@Profile("!saas")`, `SchedulingConfig`) runs
  one minute after the start, then every hour.
- **SaaS:** `SaasRecurringInvoiceJob` runs every hour. The application role cannot read other
  companies' plans, so `recurring_due_tenants(date)`, a `SECURITY DEFINER` function of the owner
  (`V13__recurring_plans.sql`), names the **active** companies with a due plan. The job then works
  in each company's context (`TenantContext.runAs`, no user, so the history rows name nobody),
  under row-level security like a request of that company. A suspended or closed company gets
  nothing, because it is read-only.

**Missed dates are caught up:** one draft per missed date, each with its own date and period, at
most `MAX_DRAFTS_PER_RUN` (24) per plan and run. A plan dated years back catches up over several
runs. A desktop app that was closed on a due date creates the drafts at its next start.

**Pausing skips dates:** a paused plan creates nothing. When it is resumed, it continues with its
first date from today on, so the dates of the pause are not caught up.

## Implementation notes

- **Table** `recurring_plan` (PostgreSQL `V5__recurring_plans.sql`, SaaS `V13`, H2 both
  `scheme-h2.sql` and `DatabaseMigration.addRecurringPlans`):
  - `source_invoice_id` (composite foreign key with `tenant_id`, `ON DELETE CASCADE`: deleting the
    source draft deletes the plan; issued invoices cannot be deleted);
  - `interval_months` 1, 3 or 12;
  - `start_date`, `end_date` (inclusive, nullable), `next_date`;
  - `active`, and `unseen_drafts` for the banner.
- **No duplicate drafts:** `RecurringInvoiceService.createDueDrafts` runs each plan in its own
  transaction under `SELECT … FOR UPDATE` (`RecurringPlanRepository.lock`). It checks the plan is
  still due, creates its drafts and moves `next_date` on in the same transaction. Two instances,
  or a run overlapping the previous one, never create the same period twice. A plan that fails is
  logged and does not stop the others.
- **API** `/api/recurring-plans`:
  - `GET` (READ);
  - `POST` with `sourceInvoiceId`, `intervalMonths`, `startDate`, `endDate`;
  - `PUT /{id}` with `intervalMonths`, `endDate`, `active`;
  - `DELETE /{id}`;
  - `POST /seen`.
  - Everything except `GET` is WRITE in `SaasRoleMatrixTest`. Another company's plan or source
    invoice answers 404 (`SaasIsolationTest`).
- **Messages:** `RecurringErrorCode` (`recurring.*`). It is a separate enum because `ErrorCode` is
  at its size limit; `errorCodes.spec.ts` reads it too.
- **Company export:** `recurring_plan` is in `CompanyFormat.TABLES` and its source in
  `REFERENCES`, so a moved company keeps its series.
- **Not done (#71 out of scope):** automatic issuing or sending, proration, usage-based billing.
