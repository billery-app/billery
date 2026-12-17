# Error responses and status codes

Every error answer of `/api/**` says **what happened** and **whose problem it is**: a stable code
the SPA translates (`errors.<code>` in `de.json` and `en.json`) and an HTTP status that matches the
cause. `ErrorResponseRulesTest` enforces the rules below in the source code.

## The rules

1. **Every 4xx and 5xx carries a body with a code** (`ErrorBody`: `message`, `code`, `params`).
   Controllers throw instead of answering with an empty body: `ApiException.notFound(…)`,
   `.badRequest(…)`, `.forbidden(…)`, or a domain exception that `ApiExceptionHandler` maps.
   Filters write with `ErrorBody.write(response, status, message)`. The only exceptions are answers
   to `<img>` requests (`saas.api.UploadController`), which no script reads, and the one listed in
   the test.
2. **The status says whose problem it is:**

   | Status | When | Retry? |
   |--------|------|--------|
   | 400 | the input cannot be used (format, missing field, invalid period) | after fixing the input |
   | 401 / 403 | not signed in / not allowed | no |
   | 404 | the addressed object does not exist | no |
   | 409 | the object's state does not allow it (issued invoice, closed company) | no |
   | 413 | too large (export limit, upload size) | with less |
   | 429 | a limit was reached, with `Retry-After` | later |
   | **500** | **a fault of Billery itself** (a bug, an unexpected exception, a failed statement) | no; report it |
   | **502** | **a service behind Billery answered with an error** (storage refused, mail server refused) | no; the configuration needs fixing |
   | **503** | **a service behind Billery or the database could not be reached**, with `Retry-After` | yes, shortly |

   A failure of something Billery depends on is never a 500.
3. **Every 5xx code is listed below** with what it means at that spot, the log line that goes with
   it, and what the operator does. A new 5xx answer gets a row here and an entry in
   `ErrorResponseRulesTest`.
4. **The answer never contains internals**: no stack trace, bucket, path, host or SQL. They go to
   the log, which the 5xx rows name.

Exceptions nobody handles end in `FailureExceptionHandler`'s catch-all: 500 `server.unexpected`
with an eight-character **reference** that also stands in the log line `Unexpected failure,
reference <ref>`, so a user's report can be matched to the stack trace. Spring's own refusals
(unreadable body, wrong method, unknown path, unsupported media type) keep their 4xx status and get
`request.invalid`, `request.methodNotAllowed`, `request.notFound` or `request.mediaType`.

## 5xx answers

| Status | Code | Meaning | Log line | What the operator does |
|--------|------|---------|----------|------------------------|
| 500 | `server.unexpected` | an exception no handler knows: a bug | `Unexpected failure, reference <ref>` with the stack trace | find the reference in the log; report or fix the bug |
| 500 | `database.failed` | a statement or transaction failed although the database was reachable (constraint, SQL error) | `Database error during <operation>` / `Transaction failed` | read the cause; usually a bug or a migration problem |
| 503 | `server.databaseUnavailable` | the database could not be reached: connection refused or lost, pool exhausted, timeout (`FailureExceptionHandler.unreachable`) | `Database error during <operation>` with a connection exception | check the database container, its disk and `max_connections`; the backend reconnects by itself |
| 502 | `server.storageRefused` | the file storage answered with an error, for example **403 SignatureDoesNotMatch** (wrong `BILLERY_FILES_S3_SECRET_KEY`), a missing bucket or missing rights | `File storage failed: <what> (the store answered <status>)` | fix the storage settings; `deploy/saas/check.sh` tests them |
| 503 | `server.storageUnavailable` | the file storage could not be reached, timed out, or answered 429 / 5xx | `File storage failed: <what> (no answer)` or `(the store answered 5xx)` | check the storage provider's status and the network; retry works once it is back |
| 500 | `upload.failed` | writing an upload to the **local** upload directory failed (self-host, desktop) | `File upload failed` | check the disk space and the rights of the uploads volume |
| 500 | `backup.writeFailed` | the desktop app could not write a manual backup | `Manual backup failed` | the user's disk is full or not writable |
| 500 | `send.notRecorded` | a mail went out, but its record in the document's history could not be stored | `Mail zu Dokument <id> wurde versendet, aber nicht in der Historie vermerkt` | do not send again; check the database |
| 502 | `mail.*`, `send.*` (`MailDeliveryException`) | the company's own mail server refused or failed (login, TLS, timeout, rejected recipient) | the mail failure, without addresses | nothing on the server; the company fixes its mail settings |
| 502 | `feedback.failed` | the feedback form could not reach its target | `Demo feedback not delivered: <reason>` | check the feedback settings of the demo |
| 502 | `feedback.failed` | the SaaS ntfy endpoint refused the notification or redirected the request | `SaaS feedback refused (HTTP <status>)` | check the dedicated topic, publish permission and token |
| 503 | `feedback.failed` | SaaS feedback delivery timed out or the connection failed | `SaaS feedback unavailable` | check ntfy and connectivity. The response includes `Retry-After` |
| 503 | — | the desktop app is about to restore a backup and was interrupted while waiting (`RestorePendingFilter`) | — | none; the app restarts |

## Implementation notes

- `api/error/ApiException` (4xx with a code), `RequestErrorCode` (the codes of this page that are
  not specific to one area), `storage/StorageException` (`Kind.REFUSED` → 502, `UNAVAILABLE` →
  503; `saas.storage.S3ObjectStore.failure` decides from the SDK's error: an answer with 429 or 5xx
  or no answer at all is unavailable, any other answer refused).
- `ApiExceptionHandler` (refusals, `@Order(HIGHEST_PRECEDENCE)`), `saas.api.SaasExceptionHandler`
  (also first) and `FailureExceptionHandler` (failures, Spring's refusals and the catch-all,
  `@Order(LOWEST_PRECEDENCE)`): Spring asks the advices in order, so the catch-all never shadows a
  specific handler.
- The SPA shows `errors.<code>`; it does not branch on 5xx statuses, so a status can be corrected
  without a frontend change.
