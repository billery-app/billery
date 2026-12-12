package de.billery.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestStatus;
import de.billery.TestWiring;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.storage.LocalFileStorage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

/**
 * The desktop app's company export into a folder (#17, #76): only the app window may call it, the
 * folder must be usable, the ZIP lands complete and never overwrites a file.
 */
@TestDatabase
class DesktopCompanyExportControllerTest {

  @TempDir Path folder;
  @TempDir Path uploads;

  private DesktopCompanyExportController controller;

  @BeforeEach
  void setUp() {
    controller =
        new DesktopCompanyExportController(
            TestWiring.companyExportService(new LocalFileStorage(uploads), TestWiring.exportRuns()),
            new NoAuditTrail(),
            new DesktopUiToken("fenster"));
  }

  private static DesktopCompanyExportController.FolderRequest in(String directory) {
    return new DesktopCompanyExportController.FolderRequest(directory);
  }

  @Test
  void onlyTheAppWindowMayExport() throws Exception {
    for (String token : new String[] {null, "", "falsch"}) {
      assertEquals(
          HttpStatus.FORBIDDEN,
          TestStatus.of(() -> controller.exportToFolder(token, in(folder.toString()))));
    }
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(0, files.count(), "nothing written without the token");
    }
  }

  @Test
  void anUnusableFolderIsRefusedWithItsCode() throws Exception {
    for (String directory :
        new String[] {null, "", "relativ/ordner", folder.resolve("fehlt").toString()}) {
      var response = controller.exportToFolder("fenster", in(directory));
      assertEquals(
          HttpStatus.BAD_REQUEST, TestStatus.of(() -> response), String.valueOf(directory));
      assertEquals("export.folderInvalid", ((Map<?, ?>) response.getBody()).get("code"));
    }
  }

  @Test
  void writesACompleteZipAndNeverOverwrites() throws Exception {
    Path first = written(controller.exportToFolder("fenster", in(folder.toString())).getBody());
    Path second = written(controller.exportToFolder("fenster", in(folder.toString())).getBody());
    assertTrue(first.getFileName().toString().startsWith("Billery-Firmenexport_"));
    assertTrue(second.getFileName().toString().endsWith(" (2).zip"), second.toString());
    try (ZipFile zip = new ZipFile(first.toFile())) {
      assertTrue(zip.getEntry("manifest.json") != null);
      assertTrue(zip.getEntry("tables/invoice.jsonl") != null);
    }
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(2, files.filter(f -> !f.toString().endsWith(".part")).count());
    }
  }

  @Test
  void aPasswordEncryptsTheExportInTheFolder() throws Exception {
    var response =
        controller.exportToFolder(
            "fenster",
            new DesktopCompanyExportController.FolderRequest(folder.toString(), "geheim"));
    Path file = written(response.getBody());
    assertTrue(file.getFileName().toString().endsWith(".zip.enc"), file.toString());
    byte[] head = java.util.Arrays.copyOf(Files.readAllBytes(file), 8);
    assertTrue(de.billery.portability.ExportCipher.isEncrypted(head), "encrypted, not a plain ZIP");
  }

  private static Path written(Object body) {
    return Path.of((String) ((Map<?, ?>) body).get("path"));
  }
}
