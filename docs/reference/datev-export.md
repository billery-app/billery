# DATEV export (#73)

The DATEV export gives the tax adviser the bookings of a period in the format DATEV
Rechnungswesen and DATEV Unternehmen online import: a **Buchungsstapel** in the EXTF format.
It sits next to the export for the tax audit (Datenträgerüberlassung, § 147 Abs. 6 AO, the
"GoBD export" in the code) and does not replace it: it holds no lines, files or change log.

Where: *Einstellungen → Steuerberater (DATEV)*. Everyone in a company can export; in SaaS only
owners and administrators change the settings. The page marks the export as a preview: the first
file should be checked by the tax adviser before regular use.

## Settings

Stored as `datev.*` keys of `user_settings` (so they travel with the company export).

| Setting | Range | Default |
|---|---|---|
| Beraternummer | 1001–9999999 | none (export refused until set) |
| Mandantennummer | 1–99999 | none (export refused until set) |
| Beginning of the fiscal year | month 1–12, always on the 1st | January |
| Sachkontenlänge | 4–8 | 4 |
| Chart of accounts | SKR03, SKR04 | SKR03 |
| Revenue accounts per tax case | digits, at most the Sachkontenlänge, not 0 | the chart's suggestion |

Suggested revenue accounts (four digits; DATEV automatic accounts, which derive the VAT):

| Tax case (`TaxTreatment`) | SKR03 | SKR04 |
|---|---|---|
| `STANDARD`, 19 % | 8400 | 4400 |
| `STANDARD`, 7 % | 8300 | 4300 |
| `REVERSE_CHARGE` (§ 13b UStG) | 8337 | 4337 |
| `TAX_EXEMPT` | 8100 | 4100 |
| `SMALL_BUSINESS` (§ 19 UStG, accounts from 2026) | 8192 | 4184 |

Offices map their clients differently; every account can be changed.

## What is booked

The issued invoices and credit notes whose document date lies in the period (drafts, offers and
dunning letters are not bookkeeping records), sorted by date and number. Per document and VAT
group (`VatCalculator`) one booking:

| Field | Value |
|---|---|
| 1 Umsatz | gross of the group (net + VAT), without sign |
| 2 Soll/Haben | `S`; `H` when the group's gross is negative |
| 7 Konto | personal account of the customer: customer id + 10^Sachkontenlänge (10000 + id at four digits) |
| 8 Gegenkonto | the revenue account of the tax case |
| 10 Belegdatum | `DDMM`; DATEV takes the year from the header's period |
| 11 Belegfeld 1 | the document number |
| 14 Buchungstext | the buyer's name from the document's party snapshot (the customer's current name for documents without one), at most 60 characters |
| 114 Festschreibung | `0` |
| 118 Generalumkehr | `"1"` on a credit note (Stornorechnung), which reverses the invoice's bookings |

Groups with a gross of 0 are left out. Payments are not exported (yet), and the Leistungsdatum
(field 115) is not set.

## The file

`EXTF_Buchungsstapel_<from>_<to>.csv`: Windows-1252, semicolons, CRLF, text fields in double
quotes with inner quotes doubled; a character outside Windows-1252 becomes `?`.

- Line 1, the header (31 fields): `"EXTF";700;21;"Buchungsstapel";13;<created yyyyMMddHHmmssSSS>;;"RE";"";"";<Beraternummer>;<Mandantennummer>;<fiscal year start>;<Sachkontenlänge>;<from>;<to>;"Billery <from>-<to>";"";1;0;0;"EUR";;"";;;"03|04";;;"";"Billery"`.
  Festschreibung is 0 so the tax adviser can still change the bookings.
- Line 2, the 125 column labels of format version 13
  (`backend/src/main/resources/datev/buchungsstapel-columns.txt`).
- Then one line of 125 fields per booking.

## Refusals (400 with an `errors.datev.*` code)

- consultant or client number missing (`datev.settingsMissing`);
- the period goes beyond the fiscal year that contains its first day (`datev.period`);
- a document number DATEV would refuse in Belegfeld 1: more than 36 characters or a character
  other than letters, digits and `_ $ & % * + - /` (`datev.documentNumber`); the number schemes
  can produce such numbers (a dot, a space), so the export names the document instead of
  writing a file DATEV rejects;
- a customer id too large for a personal account below 7 × 10^Sachkontenlänge
  (`datev.customerNumber`);
- a VAT rate other than 19 % or 7 % on a standard-taxed document (`datev.taxRate`).

More than `EXPORT_MAX_DOCUMENTS` documents answer 413, as for the tax-audit export.

## Implementation notes

- `datev/DatevSettingsService` (settings and checks), `datev/DatevExportService` (documents →
  bookings), `datev/DatevBatchWriter` (the file), `api/controller/DatevController` (`GET/PUT
  /api/settings/datev`, `GET /api/export/datev`), `desktop/DesktopDatevExportController` (`POST
  /api/desktop/export/datev`, written into a folder through `ExportFolder`). The documents of a
  period come from `export/BookkeepingRecords`, shared with the tax-audit export; items and
  customers are loaded in batches of 500.
- The file is built in memory (one fiscal year at most), unlike the streamed tax-audit ZIP.
- Audit: `AuditTrail.datevExported`, in SaaS `tenant_audit` action `DATEV_EXPORTED`, written after
  the file is built and before it is sent; a failure there stops the export.
- The field rules come from DATEV's format description (`Format_Buchungsstapel.xml` of the
  DATEV Format-Prüfprogramm, format version 13). The tests check written files against those
  patterns (`DatevFormat`, `DatevBatchWriterTest`, `DatevExportTest`), not against our own
  expectations. Before the first release the files were also to be run through DATEV's
  Prüfprogramm (Windows); see the pull request for the result.
- The suggested accounts exist twice: `DatevSettingsService.SUGGESTED` and
  `components/settings/DatevSettings.vue` (switching the chart in the form); change both.
