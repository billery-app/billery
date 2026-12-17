package de.billery.portability;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.BadRequestException;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.document.DocumentStateException;
import de.billery.export.ZipExportRun;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Moving a company (#76): export, empty database, import, and the company is the same. */
@TestDatabase
class CompanyImportTest {

  @TempDir Path uploads;

  private LocalFileStorage storage;
  private CompanyImportService imports;
  private String invoiceNumber;
  private String creditNoteNumber;

  @BeforeEach
  void company() throws Exception {
    storage = new LocalFileStorage(uploads);
    imports = TestWiring.companyImportService(storage);
    String logo = "http://127.0.0.1:8080" + storage.save(new byte[] {7, 7, 7}, "png");
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName("Rechnung");
    template.setDocumentTypeId(1);
    template.setDefault(true);
    template.setBlocks(
        "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"logoUrl\":\""
            + logo
            + "\"},\"config\":{}},{\"id\":\"t\",\"type\":\"totals\",\"order\":1,\"data\":{},\"config\":{}}]");
    TestWiring.templateRepository().save(template);
    Owner owner = TestFixtures.owner();
    owner.setLogoUrl(logo);
    TestWiring.ownerRepository().save(owner);
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var invoices = TestWiring.invoiceController();
    var line = TestFixtures.line("Beratung", bd(2), bd(100.5)).build();
    int invoice =
        invoices.createInvoice(TestFixtures.invoiceDto(customer).items(List.of(line)).build()).id();
    invoices.updateInvoiceStatus(invoice, new StatusChangeRequest(2, null, null));
    var payment =
        TestWiring.lifecycleService()
            .recordPayment(invoice, LocalDate.now(), bd(50), "Überweisung", "", "");
    TestWiring.lifecycleService().reversePayment(invoice, payment.id());
    var credit = TestWiring.lifecycleService().cancel(invoice);
    int offer =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer).documentTypeId(2).items(List.of(line)).build())
            .id();
    int converted =
        invoices.createInvoice(TestFixtures.invoiceDto(customer).items(List.of(line)).build()).id();
    // the offer points at an invoice written after it: a reference the import sets later
    TestWiring.invoiceRepository().setConvertedToInvoiceId(offer, converted);
    TestWiring.settingsRepository().updateSetting("prefix_offer", "ANG");
    TestWiring.recurringInvoiceService().create(converted, 3, LocalDate.of(2099, 1, 1), null);
    TestWiring.snippets()
        .createSnippet(
            new de.billery.api.dto.TextSnippetDto(
                null, "Intro", "Hallo {{kunde}}", false, true, false, true));
    servicePackage();
    invoiceNumber = TestWiring.invoiceRepository().findById(invoice).getDocumentNumber();
    creditNoteNumber = TestWiring.invoiceRepository().findById(credit.getId()).getDocumentNumber();
  }

  /** A package whose lines point at an article and a service and hold a note (#143). */
  private static void servicePackage() {
    int tap =
        TestWiring.articleRepository()
            .save(new de.billery.data.Article("Wasserhahn", bd(40), bd(89.9), "Stk", "", ""))
            .getId();
    int labour =
        TestWiring.serviceRepository()
            .save(new de.billery.data.Service("Montage", 0, "", bd(65), "Std", ""))
            .getId();
    var note =
        new de.billery.api.dto.ServicePackageLineDto(
            "custom", null, "inkl. Anfahrt", null, null, null, null, null, null, null, null);
    TestWiring.packages()
        .createPackage(
            new de.billery.api.dto.ServicePackageDto(
                null,
                "Wasserhahn tauschen",
                null,
                List.of(
                    new de.billery.api.dto.ServicePackageLineDto(
                        "service",
                        labour,
                        null,
                        bd(1.5),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(note)),
                    new de.billery.api.dto.ServicePackageLineDto(
                        "article", tap, null, bd(1), bd(79), null, null, null, null, null, null))));
  }

  private byte[] export(String password) throws IOException {
    CompanyExportService service =
        TestWiring.companyExportService(storage, TestWiring.exportRuns());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipExportRun run = service.prepare()) {
      service.writeTo(run, out, password == null ? null : password.toCharArray());
    }
    return out.toByteArray();
  }

  private CompanyImportService.Report importInto(byte[] export, String password)
      throws IOException {
    return imports.importCompany(
        new ByteArrayInputStream(export), password == null ? null : password.toCharArray());
  }

  @Test
  void partialWorkStaysBilledAfterAnImportWithNewIds() throws Exception {
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var line = TestFixtures.line("Fahrt", bd(1), bd(25)).build();
    var offer =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .documentTypeId(2)
                    .items(List.of(line, line))
                    .build());
    TestWiring.invoiceController()
        .updateInvoiceStatus(offer.id(), new StatusChangeRequest(3, null, null));
    var billing = TestWiring.billingService();
    var today = LocalDate.now();
    var partial =
        billing.create(
            offer.id(),
            new de.billery.document.BillingRequest(
                java.util.UUID.randomUUID(),
                de.billery.data.BillingSnapshot.Kind.PARTIAL,
                today,
                today,
                today,
                null,
                null,
                null,
                List.of(1),
                null,
                billing.summary(offer.id(), 0).revision()));
    TestWiring.lifecycleService().issue(partial.getId());
    byte[] data = export(null);
    TestDatabaseConfig.clearData();
    importInto(data, null);
    var restored = TestWiring.invoiceRepository().findByDocumentNumber(offer.invoiceNumber());
    var summary = billing.summary(restored.getId(), 0);
    assertEquals(List.of(2), summary.available());
    de.billery.TestMoney.assertAmount(25, summary.remainingNet(), 0);
  }

  @Test
  void aMovedCompanyIsTheSameCompany() throws Exception {
    byte[] export = export(null);
    TestDatabaseConfig.clearData();

    CompanyImportService.Report report = importInto(export, null);

    assertEquals(4, report.rows().get("invoice"), report.toString());
    assertEquals(2, report.rows().get("payment"));
    var snippet = TestWiring.snippets().listSnippets("mail", 0, 10).items().getFirst();
    assertEquals("Hallo {{kunde}}", snippet.text());
    assertTrue(snippet.lineDescription());
    assertFalse(snippet.documentNotes());
    var pkg = TestWiring.packages().listPackages("", 0, 10).items().getFirst();
    assertEquals("Wasserhahn tauschen", pkg.name());
    assertEquals("Montage", pkg.lines().getFirst().itemName(), "the service reference moved");
    assertEquals("inkl. Anfahrt", pkg.lines().getFirst().children().getFirst().note());
    assertEquals("Wasserhahn", pkg.lines().get(1).itemName(), "the article reference moved");
    de.billery.TestMoney.assertAmount(79, pkg.lines().get(1).unitPrice(), 0);
    var all = TestWiring.invoiceRepository().findAll();
    var invoice =
        all.stream()
            .filter(i -> invoiceNumber.equals(i.getDocumentNumber()))
            .findFirst()
            .orElseThrow();
    var credit =
        all.stream()
            .filter(i -> creditNoteNumber.equals(i.getDocumentNumber()))
            .findFirst()
            .orElseThrow();
    assertEquals(
        invoice.getId(), credit.getCancelsInvoiceId(), "the credit note cancels the moved invoice");
    assertFalse(invoice.getRenderedHtml().isEmpty(), "the frozen snapshot moved along");
    var entries = TestWiring.historyRepository().findByInvoiceId(invoice.getId());
    assertEquals(
        "IMPORTED",
        entries.get(entries.size() - 1).action(),
        "what came from elsewhere stays recognisable");

    var payments = TestWiring.paymentRepository().findByInvoiceId(invoice.getId());
    assertEquals(2, payments.size());
    assertEquals(payments.get(0).id(), payments.get(1).reversesPaymentId());

    var offer = all.stream().filter(i -> i.getDocumentTypeId() == 2).findFirst().orElseThrow();
    var target = TestWiring.invoiceRepository().findById(offer.getConvertedToInvoiceId());
    assertEquals(1, target.getDocumentTypeId(), "a reference to a later row is set afterwards");

    Owner owner = TestWiring.ownerRepository().findOwner();
    assertTrue(owner.getLogoUrl().startsWith("/uploads/"), owner.getLogoUrl());
    assertArrayEquals(new byte[] {7, 7, 7}, storage.read(owner.getLogoUrl()).orElseThrow());
    String blocks = TestWiring.templateRepository().findAll().get(0).getBlocks();
    assertTrue(blocks.contains(owner.getLogoUrl()), "the template names the moved logo");
    assertEquals("ANG", TestWiring.settingsRepository().getPrefixForDocumentType(2));
    var plans = TestWiring.recurringInvoiceService().list();
    assertEquals(1, plans.size(), "the recurring plan moved along");
    var source = TestWiring.invoiceRepository().findById(plans.get(0).sourceInvoiceId());
    assertEquals(1, source.getDocumentTypeId(), "and points at the moved invoice");
    assertEquals(3, plans.get(0).intervalMonths());
    // numbering goes on after the moved documents: no number twice
    String next = TestWiring.documentNumberService().generateDocumentNumber(1);
    assertNotEquals(invoiceNumber, next);
    assertTrue(next.compareTo(invoiceNumber) > 0, next + " after " + invoiceNumber);
  }

  @Test
  void anAddressOfAFileTheExportLacksIsDropped() throws Exception {
    try (var files = java.nio.file.Files.list(uploads)) {
      for (Path file : files.toList()) {
        java.nio.file.Files.delete(file); // the logo is gone before the export
      }
    }
    byte[] export = export(null);
    TestDatabaseConfig.clearData();

    assertEquals(1, importInto(export, null).missingFiles());

    String logo = TestWiring.ownerRepository().findOwner().getLogoUrl();
    assertTrue(logo == null || logo.isEmpty(), "no link back to the old installation: " + logo);
    String blocks = TestWiring.templateRepository().findAll().get(0).getBlocks();
    assertFalse(blocks.contains("/uploads/"), blocks);
  }

  @Test
  void aFailedImportLeavesNoFilesBehind() throws Exception {
    byte[] export = export(null);
    TestDatabaseConfig.clearData();
    long before = fileCount();
    org.springframework.transaction.support.TransactionTemplate failing =
        new org.springframework.transaction.support.TransactionTemplate() {
          @Override
          public <T> T execute(
              org.springframework.transaction.support.TransactionCallback<T> action) {
            return TestWiring.transactions()
                .execute(
                    status -> {
                      action.doInTransaction(status);
                      throw new IllegalStateException("the commit failed");
                    });
          }
        };
    CompanyImportService broken =
        new CompanyImportService(
            new de.billery.repository.CompanyImportRepository(TestWiring.jdbcClient()),
            TestWiring.settingsRepository(),
            TestWiring.historyRepository(),
            storage,
            failing,
            200L * 1024 * 1024);

    assertThrows(
        IllegalStateException.class,
        () -> broken.importCompany(new ByteArrayInputStream(export), null));

    assertEquals(before, fileCount(), "the moved logo was removed again");
    assertTrue(TestWiring.invoiceRepository().findAll().isEmpty());
  }

  private long fileCount() throws IOException {
    try (var files = java.nio.file.Files.list(uploads)) {
      return files.count();
    }
  }

  @Test
  void aDunningLetterStillBelongsToItsInvoiceAfterTheMove() throws Exception {
    TestFixtures.saveDefaultTemplate(
        de.billery.document.DocumentType.DUNNING,
        "Standardmahnung",
        de.billery.db.DatabaseMigration.DUNNING_TEMPLATE_BLOCKS);
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var overdue = de.billery.DunningScenario.issuedInvoice(customer, 10);
    TestWiring.dunningService().create(overdue.id(), de.billery.DunningScenario.request(0, "5.00"));
    byte[] export = export(null);
    TestDatabaseConfig.clearData();
    // other ids than in the source, as in any real move: a reference not rewritten points nowhere
    if (TestDatabaseConfig.usesPostgres()) {
      // the application role (SaaS suite) may not alter the table, but may draw from its sequence
      TestWiring.jdbcClient()
          .sql(
              "SELECT COUNT(nextval(pg_get_serial_sequence('invoice', 'id')))"
                  + " FROM generate_series(1, 1000)")
          .query(Long.class)
          .single();
    } else {
      TestWiring.jdbcClient().sql("ALTER TABLE invoice ALTER COLUMN id RESTART WITH 1000").update();
    }

    importInto(export, null);

    String dunned =
        TestWiring.jdbcClient()
            .sql(
                "SELECT i.document_number FROM invoice d JOIN invoice i ON i.id = d.dunned_invoice_id"
                    + " WHERE d.document_type_id = 7")
            .query(String.class)
            .single();
    assertEquals(overdue.invoiceNumber(), dunned, "the letter points at the moved invoice");
  }

  @Test
  void onlyAnEmptyCompanyTakesAnExportOver() throws Exception {
    byte[] export = export(null);
    assertThrows(DocumentStateException.class, () -> importInto(export, null));
    assertEquals(4, TestWiring.invoiceRepository().findAll().size(), "nothing was added");
  }

  @Test
  void anEncryptedExportNeedsItsPassword() throws Exception {
    byte[] export = export("geheim 123");
    TestDatabaseConfig.clearData();
    assertEquals("companyImport.passwordRequired", code(() -> importInto(export, null)));
    assertEquals("companyImport.wrongPassword", code(() -> importInto(export, "falsch")));
    assertEquals(4, importInto(export, "geheim 123").rows().get("invoice"));
  }

  @Test
  void aDamagedOrForeignFileIsRefusedBeforeAnythingIsWritten() throws Exception {
    byte[] export = export(null);
    TestDatabaseConfig.clearData();
    byte[] altered = export.clone();
    altered[altered.length / 3] ^= 0x40;
    String damaged = code(() -> importInto(altered, null));
    assertTrue(
        damaged.equals("companyImport.damaged") || damaged.equals("companyImport.notAnExport"),
        damaged);
    assertEquals(
        "companyImport.notAnExport", code(() -> importInto("keine Datei".getBytes(), null)));
    assertTrue(TestWiring.invoiceRepository().findAll().isEmpty());
  }

  private static String code(ThrowingCall call) {
    BadRequestException refused = assertThrows(BadRequestException.class, call::run);
    return refused.userMessage().code().code();
  }

  @FunctionalInterface
  private interface ThrowingCall {
    void run() throws Exception;
  }
}
