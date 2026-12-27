# Updating Billery

> **Audience:** whoever runs a self-hosted installation or uses the desktop app.
> **Scope:** how you learn that a new version exists, and how to install it safely. SaaS is
> updated by its operator. The release notes below also cover SaaS.

A new version can fix legal details (VAT, XRechnung, GoBD). Such a fix helps only once it is
installed. The database is upgraded by the new version itself when it starts: Flyway on
PostgreSQL, the H2 migrations in the desktop app. An upgraded database cannot be opened by the old
version again, so **every update starts with a backup**.

## Release notes for 0.7 — SaaS roles

Migration V17 moves existing `ACCOUNTANT` memberships and open `ACCOUNTANT` invitations to
`BOOKKEEPER` (Buchhaltung). Members keep their document work. Accepted invitations stay
unchanged. This product migration writes no entries to `tenant_audit`.

Only owners and administrators may now change the company profile and company templates.
Readers lose the GoBD export. Owners should explicitly assign `ACCOUNTANT` (Steuerberatung)
to tax advisers who need read access, the GoBD export and the tax audit package.

## How Billery tells you

Self-hosted installations and the desktop app ask GitHub at most every 12 hours for the newest
release (`GET https://api.github.com/repos/billery-app/billery/releases/latest`; GitHub's "latest"
is never a pre-release) and compare it with the installed version (#54):

- **Einstellungen → App & Hilfe → Updates** shows the installed version, the newest one with a link to its
  release notes, and "Jetzt prüfen".
- A narrow notice under the navigation says "Billery x.y.z ist verfügbar". "Ausblenden" hides it
  for that version in this browser; the next release shows it again.

**What is sent:** a plain HTTPS request without any data of the installation. Like every request,
it shows GitHub the address the installation connects from.

**Switching it off:**

- in the app: Einstellungen → App & Hilfe → Updates → "Automatisch nach neuen Versionen suchen";
- for the whole installation, so it cannot be switched on in the app: `BILLERY_UPDATE_CHECK=false`
  in `.env`. Use this for an installation without internet access or where company rules forbid
  the request.

It never asks in the public demo (`BILLERY_DEMO=true`), nor in a build without a released version
(`dev`, local builds).

## Self-hosted (Docker)

1. **Back up**, see [`backup-restore.md`](./backup-restore.md), and keep the backup until the new
   version has run for a while.
2. **Read the release notes** of every version between yours and the new one (link in
   Einstellungen → App & Hilfe → Updates, or the [releases](https://github.com/billery-app/billery/releases)).
   They name changes that need you, for example a new setting in `.env`.
3. **Set the version** in `.env`: `BILLERY_VERSION=x.y.z`. Prefer a fixed version to `latest`, so
   nothing changes unplanned on the next pull.
4. **Pull and restart:**

   ```bash
   docker compose pull
   docker compose up -d
   ```

5. **Check** that the backend is healthy, `docker compose ps` shows `healthy`, or
   `curl -fsS http://127.0.0.1:8080/api/health/ready`, and that Einstellungen shows the new version.
   Then open a document and its PDF.

**If the start fails:** read `docker compose logs backend`. A failed database migration stops the
start on purpose; nothing is half-applied, because Flyway runs each migration in a transaction.
To go back, set the previous `BILLERY_VERSION`. That works only while the database has not been
upgraded. Once it has, restore the backup from step 1 ([`backup-restore.md`](./backup-restore.md),
"Restoring") and start the previous version on it.

Do not use automatic image updates (Watchtower and the like): they upgrade the database without a
backup first, the wrong default for bookkeeping data.

## Desktop app

**From the app** (Windows, and on Linux the AppImage, `.deb` and `.rpm`): Einstellungen → App & Hilfe → Updates →
"Jetzt aktualisieren".

1. The app makes a backup first ("Jetzt sichern", into the backup folder of Einstellungen → Daten & Export →
   Datensicherung). If that fails, nothing is installed.
2. It downloads the installer of the newest release and checks its signature against the public
   key built into the app; an installer without a valid signature is refused.
3. **Windows:** the app stops its server, the installer runs without questions, and Billery
   starts again in the new version. **Linux:** the new version replaces the old one and is used
   from the next start. Close Billery and start it again. Installing a `.deb` or `.rpm` asks for
   the administrator password.

**By hand**, for example for a self-built installer that has no update (an `.msi`), or without
internet on the computer: download the installer from the release page, see
[`app-desktop/README.md`](../../app-desktop/README.md), and install it over the old version.
The data folder stays. Back it up first: Einstellungen → Daten & Export → Datensicherung → "Jetzt sichern".

The updates come from the releases built by `.github/workflows/release.yml`. How they are signed
is in [`docs/guides/desktop.md`](../guides/desktop.md#updates).
