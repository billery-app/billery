# Company export format

The company export (#17, #76) holds everything a company has in Billery, in a form another
Billery can take over: desktop app, self-hosted server or SaaS. The import takes it over into an
empty company (see *Import* below).

- **Where:** Einstellungen → Daten & Export → Firma exportieren.
  - Browser: `GET /api/company/export`; encrypted with a password: `POST /api/company/export` with
    `{"password": "…"}` (the password travels in the body, never in the address).
  - Desktop app: `POST /api/desktop/export/company` into a chosen folder.
- **Who:** in SaaS the owner of the company only (`ManagerAccess.requireOwner`). Owners can
  export with or without a password even when the company is closed or suspended. The company's
  administration log records every export before any data leaves (`COMPANY_EXPORT_REQUESTED`,
  then `COMPANY_EXPORTED` or `COMPANY_EXPORT_REFUSED`).
- **How:** one consistent database state (read-only `REPEATABLE READ` snapshot), streamed. It shares
  the slots and limits of the GoBD export (`ExportRuns`, `EXPORT_MAX_OUTPUT_BYTES`,
  `EXPORT_MAX_CONCURRENT`, `EXPORT_MAX_DURATION_MINUTES`): one export at a time per company. A
  failure on the way leaves the ZIP without its central directory; it never opens as a seemingly
  complete archive.

## Layout (format version 2)

```
manifest.json
tables/<table>.jsonl      one JSON object per row and line
files/<name>              uploaded files the data refer to
```

### `manifest.json`

| Field | Meaning |
|---|---|
| `format` | always `billery-company` |
| `formatVersion` | `2` (since #142, adds `customer_price` and preset columns); the import accepts versions `1` and `2` (a format `1` archive cannot list `customer_price`) and refuses unknown versions |
| `appVersion` | the Billery version that wrote it (`dev` for a development build) |
| `createdAt` | ISO instant |
| `tables[]` | `name`, `file`, `rows`, `sha256` of the file |
| `files[]` | `name`; `addresses`: every address under which the data name the file; then either `file` and `sha256`, or `missing: true` |

`missing` means the data name the file but the storage no longer had it. The export still runs; the
documents stay complete, because issued documents print from their frozen HTML.

### Tables

The tables are listed parents before children, the order an import inserts them in
(`CompanyFormat.TABLES`):

1. `owner`, `customer` (including `preferred_template_id`, rewritten once `invoice_template` is
   inserted; deleting a template clears it first), `article`, `service`, `customer_price` (#142;
   format version 2; `customer_id`, `article_id` and `service_id` are rewritten like the other
   references), `equipment`, `text_snippet` (including usage flags),
   `service_package`, `service_package_line` (#143; `package_id`, `parent_line_id`, `article_id`
   and `service_id` are rewritten like the other references),
   `unbilled_item` (unbilled work and
   running timers; billed rows too, `invoice_item.unbilled_item_id` is rewritten like the other
   references);
2. `invoice_template`, `invoice`, `invoice_period`, `invoice_item`, `payment`, `document_history`;
3. `document_number_series`, `user_settings`, `mail_account`, `recurring_plan` (#71; its
   `source_invoice_id` is rewritten like the other references).

Rows are ordered by `id` (`user_settings` by `setting_key`).

Every column of a table is written under its database name in lower case, so a new column is
exported without a change to the exporter. Values are:

- `null`, a string, a number or a boolean;
- decimals as strings (`"100.50"`, no precision lost);
- dates as `YYYY-MM-DD` and timestamps as an ISO local date-time;
- flags as the database stores them (H2: boolean, PostgreSQL: `0` / `1`).

Ids are the ids of the source; the import gives new ones and maps the references.

Issued documents keep everything that makes them what they are: their number, `rendered_html` (the
frozen layout), `party_snapshot` (seller and buyer at issue), payments and history.
For [progress billing](./document-types.md#progress-billing), the transfer also
preserves `billing_snapshot` and remaps `parent_invoice_id` to the imported offer.

### Not in the export

- `tenant_id`: the target has its own.
- `mail_account.password_encrypted`: its key belongs to the installation. The account comes along,
  and the password is entered again.
- Installation settings in `user_settings`: `numbering_lock`, `backup_*`, `update_check`, `tour_*`,
  `ui_language`, `migration_*`.
- SaaS-only data: members, invitations, the administration log, the sign-in log.

### Uploaded files

Logos are stored as addresses that depend on the installation:

- `http://127.0.0.1:8080/uploads/<name>` in the desktop app;
- this server's address plus `/uploads/<name>` on a self-hosted server;
- `/uploads/<tenant>/<name>?sig=…` in SaaS.

The exporter finds every such address in any text value (templates, company data, the frozen HTML
of issued documents; `CompanyFormat.UPLOAD_ADDRESS`), adds each file once under `files/<name>` and
lists the addresses. The import stores the files in its own storage and rewrites the addresses.

## Encryption (optional)

With a password the export is `Billery-Firmenexport_<date>.zip.enc` (`ExportCipher`). There is no
key file, so any installation can open it with the password.

The file starts with a header:

| Bytes | Content |
|---|---|
| 8 | the magic `BLRYENC1` |
| 16 | a random salt |
| 4 | the PBKDF2-HMAC-SHA256 iteration count (600 000; the import refuses more than 1 200 000, because the count is read before anything is authenticated) |
| 4 | a random nonce prefix |

Then the ZIP follows in chunks of 1 MiB. Each chunk has:

- a flag byte: `1` for the last chunk, otherwise `0`;
- its length (4 bytes);
- its AES-256-GCM ciphertext with the tag.

The nonce is the prefix plus the chunk's index. The flag is the chunk's associated data, so a
reordered, altered or cut-off file is refused instead of read in part. The last chunk is sealed only
when the export is complete. Neither direction holds more than one chunk in memory.

## Import

- **Where:** Einstellungen → Daten & Export → Firma importieren.
- **How:** `POST /api/company/import` with the file itself as the body (`application/octet-stream`,
  not a form). The password of an encrypted export goes Base64 of its UTF-8 bytes in
  `X-Billery-Password`.
- **Who and what is logged:** in SaaS the owner only; recorded as `COMPANY_IMPORTED` with the rows
  per table.
- **Into what:** an empty company only, that is no company data, customers, catalog, equipment, text snippets, service packages,
  documents or mail accounts. The starter templates and number series of a new company are
  replaced. Desktop and self-host return 409 `companyImport.notEmpty` for a populated company.
  In SaaS an empty active company receives the data directly, without a sign-up. If it has
  business data, the owner creates a separate company through the import (#172). The original
  company stays unchanged. The app opens the returned `tenantId`.
- **Contracts:** the SaaS dialog shows each configured agreement. For a new company send its
  current version in `X-Billery-Terms-Version` or `X-Billery-Dpa-Version`, respectively.
  Missing or outdated acceptance returns 400 `saas.legalAcceptanceRequired`. The usual ownership
  limit (409) and daily user, IP and system limits (429) apply.

The import runs in this order:

1. **Receive and check** (`ImportArchive`), before anything is written:
   - the upload goes into a temporary file, decrypted on the way, refused above
     `COMPANY_IMPORT_MAX_BYTES` (413);
   - the manifest must name `billery-company` and the known format version;
   - every table and file must match its SHA-256;
   - only the entries the manifest names are read, each with a size limit.

   Refusals answer 400 with `companyImport.notAnExport`, `.unknownVersion`, `.passwordRequired`,
   `.wrongPassword` or `.damaged`.
2. **Destination:** before creating a company, read the first owner’s `company_name`, falling back
   to first and last name, then “Importierte Firma”. Limit the name to 255 characters. A new
   company also truncates oversized owner company names to fit the column. Provisioning, quota
   claims, acceptance, imported rows and audit entries share one transaction. The new company
   receives templates from the archive, so provisioning skips the seed templates.
3. **Files:** every contained upload is stored in this installation's storage. Each address that
   named it, in any text value, is rewritten to the new address, the frozen HTML of issued documents
   included. That is the only change to them. The addresses of a file marked `missing` are removed:
   they named the old installation (in SaaS a signed URL of the old tenant), so nothing imported
   keeps pointing there.
4. **Rows**, in the same transaction, under the numbering lock, the emptiness checked
   again:
   - every row gets a new id, and references are rewritten (`CompanyFormat.REFERENCES`;
     `invoice_item.item_id` by `item_type`);
   - a reference to a later row (an offer to the invoice it became, an invoice to its period) is set
     after all tables are in (`ImportIds`);
   - columns this installation lacks are skipped and listed in the answer; values are converted to
     the target's types (H2 ↔ PostgreSQL);
   - `performed_by` of the history is left empty: it named a user of the other installation;
   - company settings are merged; the number series come along, so the next number continues after
     the moved documents and no number is given twice.

Every imported document then gets an `IMPORTED` entry in its history (by the importing user, at
the time of the import, naming the source version and the export time).

**Provenance, not proof.** The checksums protect against damage, not against an export written by
hand: no installation can prove what another one did. The `IMPORTED` entry keeps the origin visible
in the application and in the GoBD export (`historie.csv`), and the Verfahrensdokumentation tells
the business to keep the export file.

**Limits:**
- one table row (a JSON line) is read up to 16 MB and never buffered beyond that;
- a table unpacks to at most 2 GB, a file to at most 16 MB, and all entries together to 4 GB;
- the contained files together unpack to at most `COMPANY_IMPORT_MAX_BYTES`: they are stored outside
  database control, so a small archive of well-compressing files cannot leave more behind than an
  upload of that size could;
- an export lists at most 10 000 files;
- every listed file address must be a real upload address (`CompanyFormat.UPLOAD_ADDRESS`), so the
  rewriting cannot touch anything else.
Decimals written as JSON numbers stay exact (`BigDecimal`).

The answer lists the destination `tenantId`, the rows per table, the files the export marked missing, and the skipped columns.
When the import fails after storing files (a damaged reference, a failing commit), it deletes them
again (`FileStorage.delete`, in SaaS only files of the active tenant): the rows were rolled back,
nothing names the files, and they may hold personal data. A file that cannot be deleted is attached
to the failure as a suppressed exception.

Imported HTML can name resources, but the PDF renderer never loads anything from the network or the
file system: `RestrictedUserAgent` serves only embedded images and the active tenant's uploads.

