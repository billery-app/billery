package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.saas.storage.ObjectStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A failed SaaS company import from a filled company leaves nothing behind (#172): no new company,
 * no uploaded files, no sign-up counted. The sign-up limits are on (high), so a counted attempt
 * would show in {@code daily_quota}; the uploads stay in the directory to be looked at.
 */
@Import(SaasCompanyImportRollbackTest.FullDiskConfig.class)
class SaasCompanyImportRollbackTest extends SaasCompanyImportTestBase {

  private static final int HIGH = 50;

  static {
    signUpLimits =
        Map.of(
            "billery.max-companies-per-user", HIGH,
            "billery.signups-per-user-per-day", HIGH,
            "billery.signups-per-ip", HIGH,
            "billery.signups-per-day", HIGH);
    localFileStore = true;
  }

  /** Small enough that an export with a large logo is refused, large enough for the others. */
  @DynamicPropertySource
  static void importLimit(DynamicPropertyRegistry registry) {
    registry.add("company-import.max-bytes", () -> "400000");
  }

  /** Refuses the second upload while {@link #armed}; {@link #stored} keeps the keys it took. */
  static final class FullDisk implements ObjectStore {
    static volatile boolean armed = false;
    static volatile boolean recording = false;
    static final List<String> stored = new CopyOnWriteArrayList<>();

    private final ObjectStore disk;

    FullDisk(ObjectStore disk) {
      this.disk = disk;
    }

    @Override
    public void put(String key, byte[] content) throws IOException {
      if (armed && stored.size() == 1) {
        throw new IOException("no space left");
      }
      disk.put(key, content);
      if (armed || recording) {
        stored.add(key);
      }
    }

    @Override
    public Optional<InputStream> open(String key) throws IOException {
      return disk.open(key);
    }

    @Override
    public void delete(String key) throws IOException {
      disk.delete(key);
    }
  }

  /** Puts {@link FullDisk} in front of the configured store. */
  @TestConfiguration
  static class FullDiskConfig {
    @Bean
    static BeanPostProcessor fullDisk() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
          return "objectStore".equals(name) ? new FullDisk((ObjectStore) bean) : bean;
        }
      };
    }
  }

  @AfterAll
  static void reset() {
    signUpLimits = Map.of();
    localFileStore = false;
  }

  @BeforeEach
  void newDay() throws Exception {
    admin("DELETE FROM daily_quota");
  }

  private String owner;
  private int source;
  private String logoPath;

  /** A filled company with the logo, exported (encrypted with a password). */
  private byte[] filledExport(byte[] logo, String password) throws Exception {
    owner = token(idpA, "rollback-" + System.nanoTime(), System.nanoTime() + "@example.com");
    source = created(owner, "Rollback GmbH", null);
    logoPath = storedPath(fill(owner, source, "Rollback GmbH", logo));
    return export(owner, source, password);
  }

  /** The import is refused with the code, and nothing of it remains. */
  private void refused(byte[] body, String password, int status, String code) throws Exception {
    Set<String> files = storedFiles();
    assertTrue(files.contains(logoPath), "the source's logo is stored: " + logoPath + " " + files);
    int tenants = tenants();
    Map<String, String> quota = signUps();

    Reply reply = importInto(owner, source, body, new Extra(password, null, null, null));

    assertEquals(status, reply.status(), reply.body());
    assertEquals(code, reply.json().path("code").asText(), reply.body());
    assertEquals(tenants, tenants(), "no new company");
    assertEquals(files, storedFiles(), "no uploaded file left behind");
    assertEquals(quota, signUps(), "no sign-up counted");
  }

  @Test
  void aTooLargeExportIsRefused172() throws Exception {
    byte[] large = new byte[600_000];
    // nosemgrep: java.lang.security.audit.crypto.weak-random.weak-random
    new Random(172).nextBytes(large);
    System.arraycopy(PNG, 0, large, 0, 8);
    byte[] export = filledExport(large, null);
    assertTrue(export.length > 400_000, "a valid export above the limit: " + export.length);
    refused(export, null, 413, "companyImport.tooLarge");
  }

  @Test
  void aFileThatIsNoExportIsRefused172() throws Exception {
    filledExport(PNG, null);
    refused("keine Datei".getBytes(), null, 400, "companyImport.notAnExport");
  }

  @Test
  void anUnknownFormatVersionIsRefused172() throws Exception {
    byte[] export = filledExport(PNG, null);
    byte[] future =
        rewrite(
            export, "manifest.json", manifest -> withField(manifest, "formatVersion", 99), true);
    refused(future, null, 400, "companyImport.unknownVersion");
  }

  @Test
  void aDamagedTableIsRefused172() throws Exception {
    byte[] export = filledExport(PNG, null);
    byte[] damaged =
        rewrite(export, "tables/customer.jsonl", rows -> rows.replace("Kai", "Kay"), true);
    refused(damaged, null, 400, "companyImport.damaged");
  }

  @Test
  void aWrongPasswordIsRefused172() throws Exception {
    byte[] export = filledExport(PNG, "geheim 123");
    refused(export, "falsch", 400, "companyImport.wrongPassword");
  }

  @Test
  void aLateFailureRemovesTheStoredUploads172() throws Exception {
    byte[] export = filledExport(PNG, null);
    // passes every check, stores the logo, then fails on a reference to a missing invoice
    byte[] dangling =
        rewrite(
            export,
            "tables/invoice.jsonl",
            rows -> withColumn(rows, "parent_invoice_id", 999999),
            false);
    refused(dangling, null, 400, "companyImport.damaged");
  }

  /** The database refuses the commit, after the uploads and every row were written. */
  @Test
  void aDatabaseFailureAtTheCommitLeavesNothing172() throws Exception {
    byte[] export = filledExport(PNG, null);
    admin(
        "CREATE FUNCTION refuse_import_172() RETURNS trigger LANGUAGE plpgsql AS"
            + " $$ BEGIN RAISE EXCEPTION 'commit refused (#172)'; END $$",
        "CREATE CONSTRAINT TRIGGER refuse_import_172 AFTER INSERT ON customer"
            + " DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION refuse_import_172()");
    FullDisk.stored.clear();
    FullDisk.recording = true;
    try {
      refused(export, null, 500, "database.failed");
    } finally {
      FullDisk.recording = false;
      admin("DROP TRIGGER refuse_import_172 ON customer", "DROP FUNCTION refuse_import_172()");
    }
    assertEquals(1, FullDisk.stored.size(), "the logo was stored before the commit failed");
    assertTrue(!FullDisk.stored.get(0).startsWith(source + "/"), "for the new company");
  }

  @Test
  void aStorageFailureAtTheSecondUploadRemovesTheFirst172() throws Exception {
    filledExport(PNG, null);
    // any imported text may name an upload, so this customer brings the second file
    Reply second = upload(owner, source, PNG);
    assertEquals(200, second.status(), second.body());
    String url = second.json().get("url").asText();
    Reply customer =
        post(
            "/api/customers",
            owner,
            source,
            "{\"firstName\":\"Zoe\",\"lastName\":\"Zweitbild\",\"postalCode\":\"1\","
                + "\"city\":\"O\",\"street\":\""
                + url
                + "\",\"houseNumber\":1}");
    assertEquals(200, customer.status(), customer.body());
    assertTrue(storedFiles().contains(storedPath(url)), "the second source file is stored");
    byte[] export = export(owner, source, null);

    FullDisk.stored.clear();
    FullDisk.armed = true;
    try {
      refused(export, null, 500, "server.unexpected");
    } finally {
      FullDisk.armed = false;
    }

    assertEquals(1, FullDisk.stored.size(), "the first upload was stored before the failure");
    assertTrue(
        !FullDisk.stored.get(0).startsWith(source + "/"),
        "it was stored for the new company: " + FullDisk.stored);
  }
}
