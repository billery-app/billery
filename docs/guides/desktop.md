# Desktop app: build and develop

How to build the installers of the desktop app (`app-desktop/`) and work on it. Installing and
using the app: [`app-desktop/README.md`](../../app-desktop/README.md).

The GoBD tab in Daten & Export also saves an editable German procedure document
or a complete tax audit package. Choose DOCX or ODT and a destination folder.
`DesktopExportController` accepts the window token on `POST /api/desktop/export/procedure-documentation`
and `POST /api/desktop/export/audit-package`. Both use `ExportFolder` to avoid overwriting
an existing copy. The document includes the backup folder, retention count, backup on
exit and encryption status. It omits passwords and key material.

## What you need

Only for building: these are compilers and development headers, not needed to run the app.

| | |
|---|---|
| JDK | **25** (Temurin, at least 25.0.5.1); `JAVA_HOME` pointing at it. The build makes a small Java runtime from it with `jlink`. |
| Node | **24** with npm |
| Maven | 3.9 or newer |
| Rust | the stable toolchain via [rustup](https://rustup.rs), 1.94 or newer |
| Windows | Visual Studio Build Tools with "Desktop development with C++"; WebView2 (part of Windows 10 / 11) |
| macOS | Xcode command line tools (`xcode-select --install`); the app needs macOS 14 or newer |
| Linux | the Tauri packages, on Debian / Ubuntu: `libwebkit2gtk-4.1-dev libdbus-1-dev build-essential curl wget file libxdo-dev libssl-dev libayatana-appindicator3-dev librsvg2-dev pkg-config` |

## Build the installer

From the repository root:

```bash
./scripts/build-desktop.sh            # Linux, macOS: every installer type of this system
./scripts/build-desktop.sh deb        # only the named types (deb rpm appimage nsis msi dmg)
```

```powershell
.\scripts\build-desktop.ps1           # Windows
```

The script builds the SPA, puts it into the backend JAR (`-Pdesktop`), makes the Java runtime
(`jlink`), copies both to `resources/` and runs `npx tauri build`. The installers end up in
`app-desktop/target/release/bundle/`:

| System | File |
|---|---|
| Windows | `nsis/Billery_<version>_x64-setup.exe` (installs for the current user), `msi/…` |
| macOS | `dmg/Billery_<version>_<arch>.dmg`, `macos/Billery.app` |
| Linux | `appimage/…AppImage`, `deb/…deb`, `rpm/…rpm` |

## Develop

```bash
npm install          # once: the Tauri CLI
npx tauri dev        # dev run (needs resources/ from a build-desktop run)
cargo check          # must pass after a change to src/lib.rs
```

## Window and native functions

- **Loading page.** The window starts on the page bundled in the app (`splash/index.html`,
  `build.frontendDist`; logo, progress bar, German or English by the system language) while the
  backend starts; `src/lib.rs` waits for `/api/health` with this launch's instance id and then
  switches the window to `http://127.0.0.1:8080/#desktop-token=…`. Errors (port taken, backend
  not started) replace the loading page with a message.
- **No console window on Windows.** `src/main.rs` builds the release as a Windows GUI program
  (`windows_subsystem = "windows"`) and the Java process is started with `CREATE_NO_WINDOW`;
  the backend's output goes to `backend-err.log` in the data folder. A debug build
  (`npx tauri dev`) keeps the console.
- **Folder picker and "show in folder".** The plugins `dialog` and `opener` are registered in
  `src/lib.rs`; `capabilities/app-pages.json` allows the pages of `http://127.0.0.1:8080/*`
  exactly these calls (`dialog:allow-open`, `opener:allow-reveal-item-in-dir`, and
  `opener:allow-open-url` for `mailto:support@billery.de`, the help paths
  `https://billery.de/hilfe/*` and `https://billery.de/en/help/*` via `openHelpPage`, and the project's own pages
  `https://github.com/billery-app/billery/*`: documentation, licence and release notes of
  Einstellungen → App & Hilfe → Hilfe and Updates, `openProjectPage`, #18), reached through
  `window.__TAURI__` (`app.withGlobalTauri`). The window itself follows no link that leaves the
  app. The SPA uses them only through
  `frontend/src/services/platform/desktopApp.ts` (`isDesktopApp`, `pickFolder`, `showInFolder`); in a
  browser they do nothing. Used by Einstellungen → Daten & Export → Datensicherung (choose the backup folder,
  show a backup) and Daten & Export: the GoBD export goes into a chosen folder
  (`POST /api/desktop/export/gobd`, `DesktopExportController`, with the window token; written as
  `.zip.part`, renamed when complete, never overwriting a file), because the app window has no
  download folder.
- **Icons.** `icons/` is generated from `icons/source-1024.png` (`npx tauri icon
  icons/source-1024.png`, then remove the Android / iOS / Square files, which are not bundled).

## Release

`.github/workflows/desktop-release.yml` builds the installers with `build-desktop.sh` on Linux
(`ubuntu-22.04`: deb, rpm, AppImage) and Windows (NSIS), the version from the tag written into
`tauri.conf.json`. macOS (Apple silicon, dmg) is built only with the input `macos` (off by default,
also for releases): nobody can test the macOS installer at the moment; switch it on in
`release.yml` (`macos: true`) once someone can. A pre-release (`0.3.0-rc1`) gets no `.rpm`: RPM refuses `-` in
a version. It runs only

- from `release.yml` for a release tag, whose job `desktop-publish` attaches the installers and
  `SHA256SUMS-desktop.txt` to the GitHub release, each installer also under a name without the
  version (`Billery-Windows-x64-Setup.exe`, `Billery-Linux-x86_64.AppImage`,
  `Billery-Linux-amd64.deb`, `Billery-Linux-x86_64.rpm`, `Billery-macOS-arm64.dmg` when built), so
  `https://github.com/billery-app/billery/releases/latest/download/<name>` always serves the newest
  release (a website links it once; GitHub's "latest" skips pre-releases), or
- by hand (Actions → Desktop installers → Run workflow, with a version): the installers are
  workflow artifacts for 7 days, nothing is published.

One run takes about 20 minutes per runner; Windows is billed twofold, macOS (when switched on)
tenfold, so try it by hand only when the build itself changed. The installers are not signed.

How the window, the backend process, shutdown, backups and restore work together:
the implementation notes at the end of this page and [`docs/architecture/overview.md`](../architecture/overview.md).

The Java runtime: both scripts make it with `jlink` from the JDK 25 that builds the JAR
(`JAVA_HOME`; the same modules, `jdk.localedata` with German and English only, so amounts print as
`1.234,56 €`); nothing is downloaded. A JDK without `jmods` (JEP 493) links from its own runtime
image. The release workflow uses `build-desktop.sh` with the JDK of `setup-java` on every system.

- **Modules:** `jdeps` runs over the application classes and every library nested in the Spring
  Boot JAR (`BOOT-INF/lib`), on top of a fixed list of what the libraries of 0.5.0 need (the same
  list in both scripts). `jdeps` on the JAR itself sees only Spring Boot's launcher.
  - That is how 0.5.0 shipped without `jdk.xml.dom`, which the PDF renderer needs: every PDF,
    preview, DOCX/ODT and GoBD export of the desktop app failed with `NoClassDefFoundError:
    org/w3c/dom/css/CSSPrimitiveValue`.
  - A new library that needs another module is found by the discovery.
- **Smoke test:** after `jlink`, `build-desktop.sh` starts the JAR on the new runtime (Linux, H2 in
  memory, port 18299) and renders a template preview. A missing module fails only when its code
  runs, so the build fails here, before an installer is made.

For local builds, keep the version in `tauri.conf.json`, `package.json` and `Cargo.toml` in sync
with the root package entries in `package-lock.json` and the `billery` entry in `Cargo.lock`.
For release installers, the workflow writes the tag version into `tauri.conf.json` before building.

Open problems of the desktop app (code signing of the installers) are tracked in #22.

## Updates

The app updates itself with `tauri-plugin-updater` (#54); the user's side is in
[`docs/operations/updating.md`](../operations/updating.md).

- **Notice:** the backend (`update/UpdateCheck`, `GET`/`PUT /api/updates`) asks GitHub for the
  newest release and compares it with `BILLERY_APP_VERSION`, which the shell passes from
  `tauri.conf.json` (`src/lib.rs`). The same check serves self-host.
- **Install:** Einstellungen → App & Hilfe → Updates → "Jetzt aktualisieren" (`components/settings/UpdateSettings.vue`):
  "Jetzt sichern" first, then `installUpdate` in `services/platform/desktopApp.ts`. That reads
  `https://github.com/billery-app/billery/releases/latest/download/latest.json`
  (`plugins.updater.endpoints`), downloads the installer and checks its signature against
  `plugins.updater.pubkey`. The app pages may do that (`updater:default` in
  `capabilities/app-pages.json`), nothing else of the updater. On Windows the plugin calls
  `cleanup_before_exit` and ends the process before the installer runs; the shell's
  `BackendStopper` (a resource that table frees) stops the JVM first, so the installer can replace
  `app.jar` and the runtime.
- **Browser profile:** the frontend's local document-form recovery uses `localStorage` at
  `http://127.0.0.1:8080`. The configured Tauri identifier remains `de.billery.desktop`, and the
  backend origin stays fixed, so an app update does not intentionally move drafts to another
  origin/profile. This is a static configuration check; exercising persistence across two installed
  versions requires a real updater installer and is not part of the automated test suite.
- **Signing:** the updater's key pair is not the code signing of the installers. The private key
  and its password are the repository secrets `TAURI_SIGNING_PRIVATE_KEY` and
  `TAURI_SIGNING_PRIVATE_KEY_PASSWORD`. `release.yml` passes them to `desktop-release.yml`, where
  `build-desktop.sh` then adds `createUpdaterArtifacts` and Tauri writes a `.sig` next to every
  installer. `desktop-publish` builds `latest.json` from them: one entry per installer kind
  (`windows-x86_64-nsis`, `linux-x86_64-appimage`, `-deb`, `-rpm`, and `darwin-aarch64-app` when
  macOS is built), no plain `{os}-{arch}` entry. An installation of another kind finds nothing and
  keeps the manual download. Without the secrets the release still works, but without
  `latest.json`: the apps then only see the notice. On the Windows runner the build step sets
  `MSYS2_ENV_CONV_EXCL` for both secrets: Git Bash would otherwise rewrite a password that starts
  with `/` into a Windows path, and the Tauri CLI then reports "Wrong password for that key" (the
  Windows installer of v0.4.0 failed that way).
- **The key must never be lost:** installed apps accept only installers signed with it. A new key
  pair means a new public key in `tauri.conf.json`, and installations from before can then not
  update themselves any more (they need one manual install). Keep the private key and its password
  outside the repository, in a password manager, as well as in the secrets.
- Local builds without the key work as before; their installers just cannot be offered as an
  update.

## Implementation notes

Details moved here from `AGENTS.md`, which keeps only the rules an agent would otherwise get
wrong. Class and file names are current as of the move; the code is the reference.

**The Tauri window shows the bundled backend (`http://127.0.0.1:8080`), not
an embedded SPA build** — it starts on the loading page `splash/index.html`
(`build.frontendDist`, the only page in the shell) and `src/lib.rs` switches it to the backend
once `/api/health` answers with this launch's id. The backend pages may call exactly three native
functions (`capabilities/app-pages.json`: `dialog:allow-open`, `opener:allow-reveal-item-in-dir`,
`opener:allow-open-url` scoped to `mailto:support@billery.de`, the two help paths above and `https://github.com/billery-app/billery/*` (`openProjectPage`: docs, licence, release notes), plus the updater; via
`window.__TAURI__`), used only through `frontend/src/services/platform/desktopApp.ts` (backup folder,
"Im Ordner zeigen", the support mail and the project links of Einstellungen → App & Hilfe → Hilfe, GoBD export into a folder: `POST /api/desktop/export/gobd`,
`DesktopExportController`, window token). Release builds have no console window on Windows
(`windows_subsystem`, Java started with `CREATE_NO_WINDOW`). Installers: `build-desktop.sh
[bundle types]`; `.github/workflows/desktop-release.yml` builds them for a release tag (called by
`release.yml`, which attaches them) or by hand, never on pull requests (macOS runner billed
tenfold; macOS only with the input `macos`). **Updates (#54):** `tauri-plugin-updater` reads
`latest.json` of the newest release (built by `desktop-publish` from the `.sig` files, one entry
per installer kind, never a plain `{os}-{arch}`) and verifies the installer against
`plugins.updater.pubkey`; the private key is the secret `TAURI_SIGNING_PRIVATE_KEY` (+ `_PASSWORD`)
and must never be lost (a new key strands every installed app). The shell passes
`BILLERY_APP_VERSION` to the backend and stops the JVM through `BackendStopper` (freed by
`cleanup_before_exit`, which the updater calls before the Windows installer; `RunEvent::Exit` does
not run then). The backend binds to `127.0.0.1` only (desktop mode has no auth). The port
stays fixed because stored logo URLs contain it; `src/lib.rs` therefore refuses
to start (error page) when something else already answers on 8080, and only
trusts a `/api/health` response carrying its per-launch `DESKTOP_INSTANCE_ID`.
On exit it calls `POST /api/desktop/shutdown` (token-protected): the backend makes the backup
on exit (if switched on) and stops so H2 closes the database file cleanly; the shell kills the JVM
only after a 60 s grace period (`SHUTDOWN_GRACE`). **Backups** (`backend/.../desktop/`,
Spring profile `desktop`): `DesktopBackupService` writes the H2 database (`BACKUP TO`, consistent
while open) and the uploaded files as one ZIP into a chosen folder (`<app-data>/backups` by
default), on exit and on "Jetzt sichern", optionally encrypted (`BackupArchive`: AES-256-GCM per
backup, key wrapped with an RSA public key; the database stores only the public key and the
private key locked with the password, never the password),
the newest N kept (only files named `billery-<time>-<reason>.zip[.enc]` are ever deleted, and
never the safety copies `…-vor-wiederherstellung`: GoBD). A restore needs an explicit confirmation
when documents, payments, changes or uploaded files (new or changed) came after the backup
(`RestoreLoss`, 409), is staged as
`<app-data>/restore-pending.zip` and applied by `PendingRestore` in `MainApp.prepareDatabase()`
before H2 opens the file: unpack completely (limits, `BackupArchive.inside` against Zip Slip),
safety copy of the state before (encrypted with the stored public key), swap, append to
`wiederherstellungen.log` (app data and backup folder, with the numbers recounted at that moment);
the H2 migrations then upgrade an older backup; `cleanLeftovers` removes interrupted work at every
start (only the `.billery-backup-work-*` and `restore-*` folders, never a folder the user made).
While a backup copies database and uploads, new writes pause (`WriteGate.beginExclusive`); a
backup beyond the restore limits (10 000 entries, 4 GiB) is refused when it is made. While a
restore waits, `RestorePendingFilter` refuses every changing API request (409), the desktop
endpoints included (backup settings, "Jetzt sichern"); only choosing / withdrawing the restore and
the shutdown pass.
What a restore loses is counted from the snapshot time in `backup.json`, trusted only when
signed with this installation's key (`<app-data>/backup-signing.key`, `ManifestKey`: HMAC over
time, reason, the SHA-256 of the database file and of the file inventory (name and SHA-256 of
every upload); the key is in neither the database nor any
backup), the database and the files in the backup match the signed digests, and the time is plausible
(`BackupNames.trustedSnapshot`); otherwise everything counts. Before staging, the backup's
database is opened read-only in a scratch folder (`restore-check`), so a file H2 cannot open is
refused before the current state is touched, and so is one from before v0.3.0 (`BackupSchemaCheck`: its migrations are gone). The restore is staged before the
count and waits for the writes already under way (`WriteGate`, entered by `RestorePendingFilter`
before it checks), so the count is final. At the restore the number counters
(`document_number_series`) of the replaced database are carried over where higher: a document
number is never given twice (GoBD). The backup endpoints need the window's per-launch
`DESKTOP_UI_TOKEN` (`X-Desktop-Token`; the shell opens the window at `/#desktop-token=…`, the SPA
keeps it in `sessionStorage`, `services/platform/desktopToken.js`). The settings live in `user_settings`
(`backup_*`); the SPA shows the section when `GET /api/config`
says `desktop: true` (profile `desktop`, H2 file, token configured).
There is no Rust toolchain requirement for the backend build, but `cargo check`
must pass for `src/lib.rs` changes. The bundled `app.jar` (Spring Boot fat JAR) and `resources/runtime/`
(jlink'd JRE) are produced by `scripts/build-desktop.sh` / `build-desktop.ps1`,
not by `npm run build`, and are never committed (`app-desktop/.gitignore`; `resources/.gitkeep`
keeps the directory Tauri bundles, so `cargo check` works on a fresh clone).
`gen/schemas/*.json` is auto-generated by Tauri and committed.
