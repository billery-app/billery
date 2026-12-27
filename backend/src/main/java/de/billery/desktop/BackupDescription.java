package de.billery.desktop;

import static de.billery.desktop.DesktopBackupService.*;

import de.billery.config.AppConfig;
import de.billery.db.Database;
import de.billery.repository.UserSettingsRepository;

/** Public backup settings only. Neither key nor password material leaves this boundary. */
public record BackupDescription(String directory, int keep, boolean onExit, boolean encrypted) {
  /** Reads the effective values without listing backups or touching the filesystem. */
  public static BackupDescription read(UserSettingsRepository settings) {
    BackupLocations locations =
        BackupLocations.forDatabase(Database.getUrl(), AppConfig.FILES_PATH);
    String directory = settings.getSetting(KEY_DIRECTORY, "");
    if (directory.isBlank()) {
      directory =
          locations == null ? "Standardordner" : locations.defaultBackupDirectory().toString();
    }
    int keep;
    try {
      keep =
          Math.clamp(
              Integer.parseInt(settings.getSetting(KEY_KEEP, Integer.toString(DEFAULT_KEEP))),
              1,
              MAX_KEEP);
    } catch (NumberFormatException e) {
      keep = DEFAULT_KEEP;
    }
    return new BackupDescription(
        directory,
        keep,
        Boolean.parseBoolean(settings.getSetting(KEY_ON_EXIT, "true")),
        keysOf(settings.getSetting(KEY_PUBLIC_KEY, ""), settings.getSetting(KEY_LOCKED_KEY, ""))
            .isPresent());
  }
}
