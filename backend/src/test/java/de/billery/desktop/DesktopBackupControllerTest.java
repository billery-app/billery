package de.billery.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Only the app's own window may use the backup endpoints: other programs on the computer reach
 * 127.0.0.1 too, and a scheduled restore replaces the database file at the next start.
 */
class DesktopBackupControllerTest {

  private final DesktopBackupController controller = new DesktopBackupController(null, "fenster");
  private final DesktopBackupController withoutShell = new DesktopBackupController(null, "");

  @Test
  void everyEndpointRefusesARequestWithoutTheWindowToken() throws Exception {
    var restore = new DesktopBackupController.RestoreRequest("billery-x.zip", null, true);
    var settings = new DesktopBackupController.SettingsRequest("/tmp", 1, false, "");

    for (String token : new String[] {null, "", "falsch", "fenster "}) {
      assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> controller.status(token)));
      assertEquals(
          HttpStatus.FORBIDDEN, TestStatus.of(() -> controller.updateSettings(token, settings)));
      assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> controller.backupNow(token)));
      assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> controller.restore(token, restore)));
      assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> controller.cancelRestore(token)));
    }
  }

  @Test
  void withoutAConfiguredTokenNothingIsAllowed() throws Exception {
    assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> withoutShell.status("")));
    assertEquals(HttpStatus.FORBIDDEN, TestStatus.of(() -> withoutShell.status(null)));
  }
}
