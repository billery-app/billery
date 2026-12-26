package de.billery.portability;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.InvoiceTemplate;
import de.billery.db.PresetSchema;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A template a customer prefers (#142) can be deleted: the delete clears {@code
 * customer.preferred_template_id} (on H2 and PostgreSQL alike, whichever database the test runs
 * on), so no customer points at a template that is gone, and the company export written afterwards
 * imports into an empty installation.
 */
@TestDatabase
class PreferredTemplateDeletionTest {

  @TempDir Path uploads;

  private LocalFileStorage storage;
  private int preferred;
  private int customer;

  @BeforeEach
  void company() {
    PresetSchema.require();
    storage = new LocalFileStorage(uploads);
    CompanyArchives.seedCompany();
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Stammkunde");
    template.setDocumentTypeId(1);
    template.setDefault(false);
    template.setBlocks(TestFixtures.TOTALS_BLOCKS);
    preferred = TestWiring.templateRepository().save(template).getId();
    customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    TestWiring.jdbcClient()
        .sql("UPDATE customer SET preferred_template_id = :template WHERE id = :id")
        .param("template", preferred)
        .param("id", customer)
        .update();
  }

  @Test
  void deletingAPreferredTemplateClearsTheCustomersReference() {
    TestWiring.templateController().deleteTemplate(preferred);

    assertEquals(
        1,
        TestWiring.jdbcClient()
            .sql("SELECT COUNT(*) FROM customer WHERE id = :id AND preferred_template_id IS NULL")
            .param("id", customer)
            .query(Integer.class)
            .single()
            .intValue(),
        "the customer falls back to the type default");
    assertEquals(
        0,
        TestWiring.jdbcClient()
            .sql(
                "SELECT COUNT(*) FROM customer c WHERE c.preferred_template_id IS NOT NULL AND NOT"
                    + " EXISTS (SELECT 1 FROM invoice_template t"
                    + " WHERE t.id = c.preferred_template_id)")
            .query(Integer.class)
            .single()
            .intValue(),
        "no customer points at a deleted template");
  }

  @Test
  void theExportAfterTheDeleteImports() throws Exception {
    TestWiring.templateController().deleteTemplate(preferred);
    byte[] export = CompanyArchives.export(storage);
    TestDatabaseConfig.clearData();

    CompanyImportService.Report report =
        assertDoesNotThrow(
            () ->
                TestWiring.companyImportService(storage)
                    .importCompany(new ByteArrayInputStream(export), null),
            "the export after the delete is importable");

    assertEquals(2, report.rows().get("customer"), report.rows().toString());
    assertEquals(
        List.of(),
        TestWiring.jdbcClient()
            .sql(
                "SELECT preferred_template_id FROM customer WHERE preferred_template_id IS NOT NULL")
            .query(Integer.class)
            .list(),
        "no imported customer prefers a template");
  }
}
