# DATEV export (#73)

The DATEV export gives the tax adviser the bookings of a period and the customers behind them in
the format DATEV Rechnungswesen imports: two files in the **DATEV format** ("EXTF"), together in
one ZIP. It sits next to the export for the tax audit (Datenträgerüberlassung, § 147 Abs. 6 AO,
the "GoBD export" in the code) and does not replace it: it holds no lines, files or change log.

Where: *Einstellungen → Steuerberater (DATEV)*. Everyone in a company can export; in SaaS only
owners and administrators change the settings and manage share links. The page marks the export
as a preview: the first file should be checked by the tax adviser before regular use.

Two ways to the tax adviser:

- **Download** (or, in the desktop app, a folder): the company exports with its own settings and
  passes the ZIP on.
- **Share link** (SaaS and self-host): the company hands the adviser a link; the adviser enters
  their own consultant and client number on the link's page and downloads the ZIP themselves. See
  [Share links](#share-links).

## Settings

Stored as `datev.*` keys of `user_settings` (so they travel with the company export). A share
link's export uses the adviser's entries instead and stores none of them.

| Setting | Range | Default |
|---|---|---|
| Beraternummer | 1001–9999999 | none (the company's own export is refused until set) |
| Mandantennummer | 1–99999 | none (as above) |
| Beginning of the fiscal year | month 1–12, always on the 1st | January |
| Sachkontenlänge | 4–8 | 4 |
| Chart of accounts | SKR03, SKR04 | SKR03 |
| Revenue account per tax case, bank account | digits, at most the Sachkontenlänge, not 0 | the chart's suggestion |

Suggested accounts (four digits; the revenue accounts are DATEV automatic accounts, which derive
the VAT):

| Account | SKR03 | SKR04 |
|---|---|---|
| `STANDARD`, 19 % | 8400 | 4400 |
| `STANDARD`, 7 % | 8300 | 4300 |
| `REVERSE_CHARGE` (§ 13b UStG) | 8337 | 4337 |
| `TAX_EXEMPT` | 8100 | 4100 |
| `SMALL_BUSINESS` (§ 19 UStG, accounts from 2026) | 8192 | 4184 |
| Bank account (payments) | 1200 | 1800 |

Offices map their clients differently; every account can be changed.

## What is booked (`EXTF_Buchungsstapel_<from>_<to>.csv`)

Category 21 "Buchungsstapel", format version 13, 125 fields per line. **One file per calendar
year:** the Belegdatum has only day and month, DATEV takes the year from the header, and the
checker refuses a header whose "Datum von" and "Datum bis" lie in different years (error 109). A
fiscal year from March therefore gives two files, March–December and January–February; a
calendar year without bookings gets none.

**Invoices and credit notes** whose document date lies in the period (drafts, offers and dunning
letters are not bookkeeping records), one booking per document and VAT group (`VatCalculator`):

| Field | Value |
|---|---|
| 1 Umsatz | gross of the group (net + VAT), without sign |
| 2 Soll/Haben | `S`; `H` when the group's gross is negative |
| 7 Konto | personal account of the customer (Debitor): customer id + 10^Sachkontenlänge (10000 + id at four digits) |
| 8 Gegenkonto | the revenue account of the tax case |
| 10 Belegdatum | `DDMM`; DATEV takes the year from the header's period |
| 11 Belegfeld 1 | the document number |
| 14 Buchungstext | the buyer's name from the document's party snapshot (the customer's current display name for documents without one), at most 60 characters |
| 114 Festschreibung | `0` |
| 118 Generalumkehr | `"1"` on a credit note (Stornorechnung), which reverses the invoice's bookings |

**Payments** received in the period on invoices (types 1, 4, 5): the amount from the bank account
(Konto) to the customer's personal account (Gegenkonto), Belegdatum the payment date, Belegfeld 1
the **invoice's** number: DATEV clears an open item only when Belegfeld 1 of invoice and payment
are identical. A reversed payment (negative amount) is booked the other way (`H`).

Groups and payments of 0 are left out. The Leistungsdatum (field 115) is not set.

## Customers (`EXTF_Debitoren_Kreditoren_<from>_<to>.csv`)

Category 16 "Debitoren/Kreditoren", format version 5, 254 fields per line: every customer the
Buchungsstapel books to, with its personal account, so the adviser sees names and addresses
instead of bare account numbers. The customer type (#119) maps onto DATEV's Adressattyp:

| Field | Person | Company |
|---|---|---|
| 1 Konto | personal account | personal account |
| 2 Name (Unternehmen), max. 50 | – | company name |
| 4 / 5 Name / Vorname (natürl. Person), max. 30 | last / first name | – |
| 7 Adressattyp | `"1"` | `"2"` |
| 102 Ansprechpartner, max. 40 | – | contact person |

Both: 9 / 10 EU-Land / EU-UStID for a VAT ID (`DE` and the number without prefix, as in DATEV's
sample), otherwise 100 Steuernummer; 15 Adressart `STR`, 16 Straße with number (max. 36), 18 PLZ,
19 Ort, 26 Korrespondenzadresse `1`, 29 Telefon, 33 E-Mail. The master data are today's (DATEV
keeps one address per account).

## The files

- Line 1, the header (31 fields): `"EXTF";700;<category>;"<name>";<version>;<created yyyyMMddHHmmssSSS>;;"RE";"";"";<Beraternummer>;<Mandantennummer>;<fiscal year start>;<Sachkontenlänge>;…;"03|04";…`.
  A Buchungsstapel names its period (fields 15/16), Buchungstyp 1, Festschreibung **0** (so the
  adviser can still change the bookings), currency EUR and "Billery" as application; master data
  leave those empty, as DATEV's own sample does.
- Line 2, the column labels, **unquoted** as in DATEV's sample files
  (`backend/src/main/resources/datev/*-columns.txt`).
- Then the data lines; text fields in double quotes with inner quotes doubled, line breaks as
  spaces, cut to DATEV's field lengths. An empty text field is `""` too (DATEV's sample does the
  same; a bare empty one draws checker warning 110); the column lists carry DATEV's field type.
- Windows-1252 (DATEV's default; UTF-8 would need a BOM and is not read by DATEV's console
  importer), CRLF; a character outside Windows-1252 becomes `?`.
- At most 99,999 bookings per Buchungsstapel; the document limit `EXPORT_MAX_DOCUMENTS` (10,000)
  stays far below it.

## Refusals (400 with an `errors.datev.*` code)

- consultant or client number missing (`datev.settingsMissing`; on a share link
  `datev.linkNumbers`);
- the period goes beyond the fiscal year that contains its first day (`datev.period`);
- a document number DATEV would refuse in Belegfeld 1: more than 36 characters or a character
  other than letters, digits and `_ $ & % * + - /` (`datev.documentNumber`); the number schemes
  can produce such numbers (a dot, a space), so the export names the document instead of writing
  a file DATEV rejects;
- a customer id too large for a personal account below 7 × 10^Sachkontenlänge
  (`datev.customerNumber`);
- a VAT rate other than 19 % or 7 % on a standard-taxed document (`datev.taxRate`).

More than `EXPORT_MAX_DOCUMENTS` documents and payments together answer 413 (counted before they
are loaded), as for the tax-audit export.

## Share links

The company hands its tax adviser a link instead of an account; it keeps control and the adviser
needs no Billery account for the one client.

- **Creating** (owners and administrators; not in the desktop app, which nobody else can reach):
  validity 1–90 days (default 14), optionally a period the link releases, optionally a six-digit
  PIN. The link and the PIN are shown **once**; the company passes the PIN on separately (e.g. by
  phone).
- **The adviser's page** `/datev-link#<token>`: runs outside the app (no sign-in, no navigation,
  only the company's name). A link with PIN shows **nothing but the PIN field** first: without the
  PIN the server answers only that one is needed, not even whose link it is; a wrong PIN counts
  toward the lock there too (header `X-Datev-Link-Pin`). Then the page asks for consultant and client number, fiscal year, account length,
  chart, accounts and period, and downloads the same ZIP. The entries are used for that download
  and **not stored**.
- **Control:** the company sees each link's validity, period, PIN, whether it is locked, how often
  and when it was used, and can revoke it at once. In SaaS, creating, revoking, locking and every
  download are in the administration log (`DATEV_LINK_CREATED`, `DATEV_LINK_REVOKED`,
  `DATEV_LINK_LOCKED`, `DATEV_EXPORTED` "über Freigabe-Link").

Security:

- The token has 256 random bits; only its SHA-256 hash is stored. It is in the **URL fragment**,
  which browsers send neither to the server nor as referrer; the page passes it in the
  `X-Datev-Link` header, so it appears in no access log. The page sets `no-referrer`; the answers
  are `no-store` and send `Referrer-Policy: no-referrer`.
- A link works only for the DATEV export of its company, only for its period, until it expires
  or is revoked.
- The PIN is stored salted and stretched (PBKDF2-HMAC-SHA256) and compared in constant time; five
  wrong PINs lock the link (410), also for the right PIN. Every attempt is reserved **before** the
  PIN is checked, with one conditional update (`failed_pins < 5`); a right PIN gives its attempt
  back. So parallel requests can never check more than five PINs, and none is checked once the
  link is locked (`DatevShareLinkTest.parallelWrongPinsCannotCheckMoreThanFiveAttempts`).
- What a link cannot prevent: whoever holds link (and PIN) can download until expiry or
  revocation, as often as they like; the link endpoint has no request limit of its own (the
  SaaS request limits count per signed-in user or company). Short validity, the period and
  revocation bound it; the download count shows its use.

Answers: 404 for an unknown, revoked or expired link (or a closed company), 410 for a locked one,
403 for a wrong PIN (with the tries left), 400 as above.

## Later: DATEV's online APIs

Researched in December 2026 (developer.datev.de), not built:

- `accounting:extf-files` (Buchungsdatenservice) uploads the same EXTF files straight into the
  DATEV data centre, `accounting:documents` the documents to "Belege online", and
  `accounting:clients` lists the clients a DATEV user may reach, so nobody would type consultant
  and client number.
- Sign-in is OIDC with PKCE through the user's DATEV login. A *confidential* client (HTTPS
  redirect) may hold a two-year token per client (SaaS); a *public* client may redirect to
  `http://localhost` but gets no long-term token (desktop: sign in per export); self-host
  instances have no registrable redirect URL.
- Production needs DATEV's technical acceptance and a partner contract (monthly fee and click
  price); the office orders the Buchungsdatenservice per client. Whether Billery becomes a DATEV
  partner is a business decision; until then the file export works without any of it.

## Implementation notes

- `datev/DatevSettingsService` (settings and checks), `datev/DatevExportService` (checks, loads
  documents in batches of 500, payments and customers, builds the ZIP), `datev/DatevBookings`
  (documents and payments → bookings), `datev/DatevBatchWriter` and `datev/DatevMasterDataWriter`
  on `datev/ExtfFile` (header, labels, quoting, encoding), `api/controller/DatevController`
  (`GET/PUT /api/settings/datev`, `GET /api/export/datev`), `desktop/DesktopDatevExportController`
  (`POST /api/desktop/export/datev`, the ZIP into a folder through `ExportFolder`). The documents
  of a period come from `export/BookkeepingRecords`, shared with the tax-audit export; payments
  from `PaymentRepository.findInvoicePaymentsBetween`.
- Share links: `datev/DatevShareLinkService`, `datev/ShareLinkSecrets`,
  `repository/DatevShareLinkRepository` (table `datev_share_link`: PostgreSQL `V9`, both H2
  schemas, `DatabaseMigration.addDatevShareLinks`; not part of the company export, a grant of this
  installation), `api/controller/DatevLinkController` (`/api/settings/datev/links`, managers) and
  `DatevSharedExportController` (`GET /api/datev-link`, `POST /api/datev-link/export`, open). The
  company of a token: `tenant/ShareLinkScope`; in SaaS `SaasShareLinkScope` asks the `SECURITY
  DEFINER` function `datev_link_tenant` (saas `V14`) and runs the work in that company's context
  under row-level security ([`multi-tenancy.md`](../architecture/multi-tenancy.md)). The SPA starts
  the adviser's page `views/DatevLinkPage.vue` from `main.js` before the sign-in.
- The ZIP is built in memory (one fiscal year at most), unlike the streamed tax-audit ZIP.
- The field rules come from DATEV's format description (`Format_Buchungsstapel.xml` and
  `Format_Debitoren_Kreditoren.xml` of the DATEV Format-Prüfprogramm) and the sample files on
  developer.datev.de. DATEV's Format-Prüfprogramm (2.2.3.0) found, on the first sample files,
  error 109 (a period across New Year) and warning 110 (bare empty text fields); both are fixed.
  Note that it opens only files named `EXTF_*.csv` / `DTVF_*.csv`. The tests check written files
  against those rules (`DatevFormat`,
  `DatevBatchWriterTest`, `DatevExportTest`, `DatevShareLinkTest`, `SaasDatevLinkTest`), not
  against our own expectations. Before the first release the files are to be run through DATEV's
  Prüfprogramm (Windows); see the pull request for the result.
- The suggested accounts exist twice: `DatevSettingsService.SUGGESTED` and
  `frontend/src/utils/datevAccounts.ts`; change both.
