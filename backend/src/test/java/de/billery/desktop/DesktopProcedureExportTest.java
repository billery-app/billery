package de.billery.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.ApiExceptionHandler;
import de.billery.audit.NoAuditTrail;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.export.OfficeText;
import de.billery.export.ProcedureFixture;
import de.billery.export.ProcedureText;
import de.billery.repository.UserSettingsRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * #75 in the desktop app, whose window has no download folder: {@code POST
 * /api/desktop/export/procedure-documentation} ({@code {"format", "directory"}}) and {@code POST
 * /api/desktop/export/audit-package} ({@code {"from", "to", "documents", "format", "directory"}})
 * write the Verfahrensdokumentation or the audit package into the picked folder through {@link
 * ExportFolder} and answer {@code {"path": …}}; only the app window ({@code X-Desktop-Token}). The
 * document says "Desktop" and carries the desktop backup settings in both of their states.
 */
@TestDatabase
class DesktopProcedureExportTest {

  private static final String DOC = "/api/desktop/export/procedure-documentation";
  private static final String PACKAGE = "/api/desktop/export/audit-package";
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String PUBLIC_KEY = "pubkey-Nordlicht-9a8b7c6d5e";
  private static final String LOCKED_KEY = "lockedkey-Nordlicht-1d2e3f4a5b";

  @TempDir Path folder;
  @TempDir Path backups;

  private MockMvc http;
  private UserSettingsRepository settings;

  @BeforeEach
  void setUp() {
    System.setProperty("billery.app-version", "9.8.7");
    TestFixtures.saveDefaultTemplate(1, "Default", TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(ProcedureFixture.owner(false));
    settings = TestWiring.settingsRepository();
    http =
        MockMvcBuilders.standaloneSetup(
                new DesktopExportController(
                    TestWiring.gobdExportService(),
                    new NoAuditTrail(),
                    new DesktopUiToken("fenster")))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();
  }

  @AfterEach
  void resetVersion() {
    System.clearProperty("billery.app-version");
  }

  private MockHttpServletResponse send(String path, String token, Map<String, Object> body)
      throws Exception {
    var request = post(path).contentType(MediaType.APPLICATION_JSON);
    if (token != null) {
      request = request.header("X-Desktop-Token", token);
    }
    return http.perform(request.content(JSON.writeValueAsString(body))).andReturn().getResponse();
  }

  private static Map<String, Object> docBody(String format, String directory) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (format != null) {
      body.put("format", format);
    }
    body.put("directory", directory);
    return body;
  }

  private static Map<String, Object> packageBody(String format, String directory) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("from", "2026-01-01");
    body.put("to", "2026-12-31");
    body.put("documents", false);
    body.putAll(docBody(format, directory));
    return body;
  }

  /** Writes one file and returns where it landed. */
  private Path written(String path, Map<String, Object> body, String label) throws Exception {
    MockHttpServletResponse response = send(path, "fenster", body);
    assertEquals(200, response.getStatus(), "Status " + label);
    Path file = Path.of(JSON.readTree(response.getContentAsByteArray()).path("path").asText(""));
    Path directory = Path.of(String.valueOf(body.get("directory")));
    assertTrue(file.isAbsolute() && directory.equals(file.getParent()), label + ": im Ordner");
    assertTrue(Files.isRegularFile(file), label + ": Datei geschrieben");
    return file;
  }

  @Test
  void onlyTheAppWindowMayWrite() throws Exception {
    for (String token : new String[] {null, "", "falsch"}) {
      assertEquals(403, send(DOC, token, docBody("docx", folder.toString())).getStatus());
      assertEquals(403, send(PACKAGE, token, packageBody("odt", folder.toString())).getStatus());
    }
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(0, files.count(), "ohne Token nichts geschrieben");
    }
  }

  @Test
  void anUnusableFolderPeriodOrFormatIsRefused() throws Exception {
    for (String directory :
        new String[] {"", "relativ/ordner", folder.resolve("fehlt").toString()}) {
      assertEquals(400, send(DOC, "fenster", docBody("docx", directory)).getStatus(), "Ordner");
      assertEquals(400, send(PACKAGE, "fenster", packageBody("docx", directory)).getStatus());
    }
    Map<String, Object> reversed = packageBody("docx", folder.toString());
    reversed.put("from", "2026-12-31");
    reversed.put("to", "2026-01-01");
    assertEquals(400, send(PACKAGE, "fenster", reversed).getStatus(), "Zeitraum");
    assertEquals(400, send(DOC, "fenster", docBody("pdf", folder.toString())).getStatus());
    assertEquals(400, send(PACKAGE, "fenster", packageBody("pdf", folder.toString())).getStatus());
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(0, files.count(), "nichts geschrieben");
    }
  }

  @Test
  void writesWithoutOverwritingAndThePackageHoldsTheSameDocument() throws Exception {
    for (String format : new String[] {null, "docx", "odt"}) {
      String expected = format == null ? "docx" : format;
      String label = format == null ? "ohne format" : format;
      // each format and kind in its own empty folder: the names "(2)" do not depend on the others
      String docs =
          Files.createDirectory(
                  folder.resolve(
                      "dokument-" + expected + "-" + (format == null ? "standard" : "gewaehlt")))
              .toString();
      String packs =
          Files.createDirectory(
                  folder.resolve(
                      "paket-" + expected + "-" + (format == null ? "standard" : "gewaehlt")))
              .toString();
      Path first = written(DOC, docBody(format, docs), "Dokument " + label);
      Path second = written(DOC, docBody(format, docs), "Dokument " + label);
      String firstName = first.getFileName().toString();
      String secondName = second.getFileName().toString();
      assertTrue(firstName.endsWith("." + expected), "Endung " + label);
      assertTrue(
          secondName.endsWith(" (2)." + expected) && !secondName.equals(firstName),
          "kein Überschreiben " + label);
      List<String> single = OfficeText.paragraphs(expected, Files.readAllBytes(first));

      Path zip = written(PACKAGE, packageBody(format, packs), "Paket " + label);
      Path again = written(PACKAGE, packageBody(format, packs), "Paket " + label);
      assertTrue(
          zip.getFileName().toString().endsWith("2026-01-01_2026-12-31.zip"), "Paketname " + label);
      assertTrue(
          again.getFileName().toString().endsWith("2026-01-01_2026-12-31 (2).zip"),
          "Paket ohne Überschreiben " + label);
      byte[] office = null;
      boolean gobd = false;
      for (var entry : OfficeText.entries(Files.readAllBytes(zip), "Paket").entrySet()) {
        gobd |= entry.getKey().startsWith("GoBD-Export_") && entry.getKey().endsWith(".zip");
        if (entry.getKey().startsWith("Verfahrensdokumentation")
            && entry.getKey().endsWith("." + expected)) {
          office = entry.getValue();
        }
      }
      assertTrue(gobd, "GoBD-Export im Paket " + label);
      assertTrue(office != null, "Verfahrensdokumentation im Paket " + label);
      OfficeText.assertSameParagraphs(
          single, OfficeText.paragraphs(expected, office), "Desktop Paket gegen Datei " + label);
    }
    try (Stream<Path> files = Files.walk(folder)) {
      assertFalse(
          files.anyMatch(f -> f.getFileName().toString().endsWith(".part")), "keine Teildatei");
    }
  }

  private List<String> document(String format) throws Exception {
    return OfficeText.paragraphs(
        format, Files.readAllBytes(written(DOC, docBody(format, folder.toString()), format)));
  }

  @Test
  void theDocumentSaysDesktopAndCarriesTheDatabase() throws Exception {
    boolean postgres = TestDatabaseConfig.usesPostgres();
    Pattern mode = ProcedureText.label("betriebsart|installationsart");
    for (String format : new String[] {"docx", "odt"}) {
      List<String> doc = document(format);
      int at = OfficeText.indexOf(doc, mode, ProcedureText.p("desktop"));
      assertTrue(at >= 0, format + ": Betriebsart Desktop");
      assertFalse(
          ProcedureText.p("self-?host|(?<!\\p{L})saas(?!\\p{L})").matcher(doc.get(at)).find(),
          format + ": nur Desktop");
      assertTrue(
          ProcedureText.field(
              doc,
              ProcedureText.label("datenbank\\w*"),
              postgres ? "PostgreSQL" : "H2",
              postgres ? "H2" : "PostgreSQL"),
          format + ": Datenbanktyp");
      assertTrue(
          OfficeText.indexOf(doc, ProcedureText.p("version"), ProcedureText.p("9\\.8\\.7")) >= 0,
          format + ": Version");
    }
  }

  @Test
  void backupSettingsInBothStates() throws Exception {
    Pattern directory = ProcedureText.label("sicherungsordner");
    Pattern keep = ProcedureText.label("aufbewahrte\\s+sicherungen|anzahl[^:]*sicherungen");
    Pattern onExit = ProcedureText.label("sicherung\\s+beim\\s+beenden");
    Pattern encrypted = ProcedureText.label("verschlüsselung");

    // unset: the default number kept, the default folder, backup on exit, no encryption
    for (String format : new String[] {"docx", "odt"}) {
      List<String> doc = document(format);
      assertTrue(
          ProcedureText.field(doc, keep, Integer.toString(DesktopBackupService.DEFAULT_KEEP)),
          format + ": Standardanzahl");
      assertTrue(
          doc.stream().anyMatch(p -> directory.matcher(p).find()),
          format + ": Sicherungsordner genannt (Standardordner)");
      assertTrue(ProcedureText.yesNo(doc, onExit, true), format + ": beim Beenden (Standard an)");
      assertTrue(ProcedureText.yesNo(doc, encrypted, false), format + ": unverschlüsselt");
    }

    settings.updateSetting(DesktopBackupService.KEY_DIRECTORY, backups.toString());
    settings.updateSetting(DesktopBackupService.KEY_KEEP, "7");
    settings.updateSetting(DesktopBackupService.KEY_ON_EXIT, "false");
    for (String format : new String[] {"docx", "odt"}) {
      List<String> doc = document(format);
      assertTrue(ProcedureText.field(doc, directory, backups.toString()), format + ": Ordner");
      assertTrue(ProcedureText.field(doc, keep, "7"), format + ": Anzahl");
      assertTrue(ProcedureText.yesNo(doc, onExit, false), format + ": beim Beenden aus");
      assertTrue(ProcedureText.yesNo(doc, encrypted, false), format + ": ohne Schlüssel");
    }

    settings.updateSetting(DesktopBackupService.KEY_ON_EXIT, "true");
    settings.updateSetting(DesktopBackupService.KEY_PUBLIC_KEY, PUBLIC_KEY);
    settings.updateSetting(DesktopBackupService.KEY_LOCKED_KEY, LOCKED_KEY);
    Map<String, String> secrets = new LinkedHashMap<>(ProcedureFixture.secrets());
    secrets.put("backup-public-key", PUBLIC_KEY);
    secrets.put("backup-locked-key", LOCKED_KEY);
    ProcedureFixture.mailAccount();
    for (String format : new String[] {"docx", "odt"}) {
      Path file = written(DOC, docBody(format, folder.toString()), format);
      byte[] bytes = Files.readAllBytes(file);
      List<String> doc = OfficeText.paragraphs(format, bytes);
      assertTrue(ProcedureText.yesNo(doc, onExit, true), format + ": beim Beenden an");
      assertTrue(ProcedureText.yesNo(doc, encrypted, true), format + ": verschlüsselt");
      OfficeText.assertNoSecrets(secrets, OfficeText.deepEntries(bytes, 3, format), format);
      Path zip = written(PACKAGE, packageBody(format, folder.toString()), "Paket " + format);
      OfficeText.assertNoSecrets(
          secrets, OfficeText.deepEntries(Files.readAllBytes(zip), 3, "Paket"), "Paket");
    }
  }
}
