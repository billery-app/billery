# Desktop app: build and develop

How to build the installers of the desktop app (`app-desktop/`) and work on it. Installing and
using the app: [`app-desktop/README.md`](../../app-desktop/README.md).

## What you need

Only for building: these are compilers and development headers, not needed to run the app.

| | |
|---|---|
| JDK | **25** (Temurin, at least 25.0.5.1); `JAVA_HOME` pointing at it. The build makes a small Java runtime from it with `jlink`. |
| Node | **24** with npm |
| Maven | 3.9 or newer |
| Rust | the stable toolchain via [rustup](https://rustup.rs) |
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
  `opener:allow-open-url` for `mailto:support@billery.de` and the project's own pages
  `https://github.com/billery-app/billery/*`: documentation, licence and release notes of
  Einstellungen → Hilfe and Updates, `openProjectPage`, #18), reached through
  `window.__TAURI__` (`app.withGlobalTauri`). The window itself follows no link that leaves the
  app. The SPA uses them only through
  `frontend/src/services/desktopApp.ts` (`isDesktopApp`, `pickFolder`, `showInFolder`); in a
  browser they do nothing. Used by Einstellungen → Datensicherung (choose the backup folder,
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
`AGENTS.md` (desktop shell) and [`docs/architecture/overview.md`](../architecture/overview.md).

The Java runtime: both scripts make it with `jlink` from the JDK 25 that builds the JAR
(`JAVA_HOME`; the same modules, `jdk.localedata` with German and English only, so amounts print as
`1.234,56 €`); nothing is downloaded. A JDK without `jmods` (JEP 493) links from its own runtime
image. The release workflow uses `build-desktop.sh` with the JDK of `setup-java` on every system.

The version in `tauri.conf.json`, `package.json` and `Cargo.toml` is the last release; the release
workflow writes the tag's version into `tauri.conf.json`, so a local build carries the version it
was built from, and an installer of a newer release replaces it.

Open problems of the desktop app (code signing of the installers) are tracked in #22.

## Updates

The app updates itself with `tauri-plugin-updater` (#54); the user's side is in
[`docs/operations/updating.md`](../operations/updating.md).

- **Notice:** the backend (`update/UpdateCheck`, `GET`/`PUT /api/updates`) asks GitHub for the
  newest release and compares it with `BILLERY_APP_VERSION`, which the shell passes from
  `tauri.conf.json` (`src/lib.rs`). The same check serves self-host.
- **Install:** Einstellungen → Updates → "Jetzt aktualisieren" (`components/UpdateSettings.vue`):
  "Jetzt sichern" first, then `installUpdate` in `services/desktopApp.ts`. That reads
  `https://github.com/billery-app/billery/releases/latest/download/latest.json`
  (`plugins.updater.endpoints`), downloads the installer and checks its signature against
  `plugins.updater.pubkey`. The app pages may do that (`updater:default` in
  `capabilities/app-pages.json`), nothing else of the updater. On Windows the plugin calls
  `cleanup_before_exit` and ends the process before the installer runs; the shell's
  `BackendStopper` (a resource that table frees) stops the JVM first, so the installer can replace
  `app.jar` and the runtime.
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
