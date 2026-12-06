# Company export format

The company export (#17, #76) holds everything a company has in Billery, in a form another
Billery can take over: desktop app, self-hosted server or SaaS. Step 1 (this version) is the
export. The import into an empty company follows; it will read exactly this format.

- **Where:** Settings → Daten & Export → Firmen-Export.
  - Browser: `GET /api/company/export`.
  - Desktop app: `POST /api/desktop/export/company` into a chosen folder.
- **Who:** in SaaS the owner of the company only (`ManagerAccess.requireOwner`). Every export is
  recorded in the company's administration log before any data leaves (`COMPANY_EXPORT_REQUESTED`,
  then `COMPANY_EXPORTED` or `COMPANY_EXPORT_REFUSED`).
- **How:** one consistent database state (read-only `REPEATABLE READ` snapshot), streamed. It shares
  the slots and limits of the GoBD export (`ExportRuns`, `EXPORT_MAX_OUTPUT_BYTES`,
  `EXPORT_MAX_CONCURRENT`, `EXPORT_MAX_DURATION_MINUTES`): one export at a time per company. A
  failure on the way leaves the ZIP without its central directory; it never opens as a seemingly
  complete archive.

## Layout (format version 1)

```
manifest.json
tables/<table>.jsonl      one JSON object per row and line
files/<name>              uploaded files the data refer to
```

### `manifest.json`

| Field | Meaning |
|---|---|
| `format` | always `billery-company` |
| `formatVersion` | `1`; an import refuses versions it does not know |
| `appVersion` | the Billery version that wrote it (`dev` for a development build) |
| `createdAt` | ISO instant |
| `tables[]` | `name`, `file`, `rows`, `sha256` of the file |
| `files[]` | `name`; `addresses`: every address under which the data name the file; then either `file` and `sha256`, or `missing: true` |

`missing` means the data name the file but the storage no longer had it. The export still runs; the
documents stay complete, because issued documents print from their frozen HTML.

### Tables

The tables are listed parents before children, the order an import inserts them in
(`CompanyFormat.TABLES`):

1. `owner`, `customer`, `article`, `service`, `equipment`;
2. `invoice_template`, `invoice`, `invoice_period`, `invoice_item`, `payment`, `document_history`;
3. `document_number_series`, `user_settings`, `mail_account`.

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
