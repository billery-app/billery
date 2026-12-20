# Billery Desktop

The desktop app: Billery as a program on your own computer, without a server. A Tauri 2 window
(`src/lib.rs`) starts the bundled backend (Spring Boot with an H2 database file and its own Java
runtime) on `127.0.0.1:8080` and shows it; nothing is reachable from the network.

Installing needs nothing besides the installer: it brings its own Java runtime, and the Linux
packages (`.deb`, `.rpm`) declare the libraries they need, so the package manager installs them;
the AppImage carries them itself. The installers for Windows and Linux are attached to the GitHub
releases (from the first release after #22; `SHA256SUMS-desktop.txt` holds their checksums); for
macOS there is no ready-made installer for now, build it yourself. The newest version is always
at these addresses:

- Windows: <https://github.com/billery-app/billery/releases/latest/download/Billery-Windows-x64-Setup.exe>
- Linux AppImage: <https://github.com/billery-app/billery/releases/latest/download/Billery-Linux-x86_64.AppImage>
- Linux `.deb`: <https://github.com/billery-app/billery/releases/latest/download/Billery-Linux-amd64.deb>
- Linux `.rpm`: <https://github.com/billery-app/billery/releases/latest/download/Billery-Linux-x86_64.rpm> To build one yourself,
see [`docs/guides/desktop.md`](../docs/guides/desktop.md), which also covers developing the app.

## Install and start

- **Windows:** run the `…-setup.exe`. The installer is not signed: SmartScreen warns, "More info"
  → "Run anyway".
- **macOS:** open the `.dmg` and drag Billery into Applications. The app is not signed: open it the
  first time with right click → Open (or `xattr -cr /Applications/Billery.app`).
- **Linux:** make the AppImage executable (`chmod +x`) and start it, or install the `.deb` / `.rpm`.

A loading screen shows while the bundled server starts (a few seconds). Enter the company details (Einstellungen
→ Firmendaten) before the first document; the introductory tour starts while there are no documents.

## Updates

Billery tells you when a new version exists (a notice under the navigation, Einstellungen →
App & Hilfe → Updates). "Jetzt aktualisieren" there makes a backup, downloads the signed installer of the newest
release and installs it: on Windows Billery starts again in the new version, on Linux the new
version is used from the next start. Your data stays. Details, switching the check off and updating
by hand: [`docs/operations/updating.md`](../docs/operations/updating.md).

## Where the data is

Everything lives in the app's data folder (identifier `de.billery.desktop`):

| System | Folder |
|---|---|
| Windows | `%APPDATA%\de.billery.desktop` |
| macOS | `~/Library/Application Support/de.billery.desktop` |
| Linux | `~/.local/share/de.billery.desktop` |

Inside: `database*` (H2), `files/` (logos and uploads), `backups/` (unless another backup folder
is chosen), `app.log` / `backend-err.log`, and the keys of the backup signature and the mail
passwords. **Uninstalling keeps this folder**; back it up or use Einstellungen → Daten & Export → Datensicherung
before you move to another computer. The backup folder and the folder of a GoBD export
(Einstellungen → Daten & Export → GoBD-Export) are chosen with the system's folder dialog; "Im Ordner zeigen"
opens the file manager at a backup or an export.
