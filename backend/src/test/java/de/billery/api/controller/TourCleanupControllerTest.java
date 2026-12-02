package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.dto.TourCleanupRequest;
import de.billery.api.dto.TourCleanupResult;
import de.billery.data.Article;
import de.billery.data.Customer;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.data.Service;
import de.billery.data.TestDatabaseConfig;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.service.DocumentStateException;
import de.billery.service.TourCleanupService;
import de.billery.tour.TourRecords;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link TourCleanupController}: permanently removes practice records created during the
 * interactive onboarding tour while enforcing GoBD retention rules for issued documents.
 */
class TourCleanupControllerTest {

  private static final String DEFAULT_BLOCKS =
      "[{\"id\":\"1\",\"type\":\"header\",\"config\":{}},"
          + "{\"id\":\"2\",\"type\":\"items_table\",\"config\":{}}]";

  private TourCleanupController cleanupController;
  private InvoiceController invoiceController;
  private TourRecords records;

  @BeforeAll
  static void setup() throws Exception {
    TestDatabaseConfig.setupH2Database();
  }

  @AfterAll
  static void tearDown() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @BeforeEach
  void fresh() throws Exception {
    TestDatabaseConfig.clearData();
    for (int type = 1; type <= 4; type++) {
      InvoiceTemplate template = new InvoiceTemplate();
      template.setName("Default " + type);
      template.setDocumentTypeId(type);
      template.setDefault(true);
      template.setBlocks(DEFAULT_BLOCKS);
      TestWiring.templateRepository().save(template);
    }
    records = new TourRecords(TestWiring.settingsRepository());
    TourCleanupService service =
        new TourCleanupService(
            TestWiring.invoiceRepository(),
            TestWiring.historyRepository(),
            TestWiring.templateRepository(),
            TestWiring.serviceRepository(),
            TestWiring.articleRepository(),
            TestWiring.customerRepository(),
            TestWiring.ownerRepository(),
            TestWiring.transactions(),
            records);
    cleanupController = new TourCleanupController(service);
    invoiceController = TestWiring.invoiceController();
  }

  private Owner createOwner() {
    Owner owner =
        new Owner(
            0,
            "Max",
            "Mustermann",
            "Muster GmbH",
            "GmbH",
            "12345",
            "Musterstadt",
            "Musterweg",
            1,
            "01234",
            "info@muster.invalid",
            "",
            "DE123456789",
            "DE02120300000000202051",
            false);
    Owner saved = TestWiring.ownerRepository().save(owner);
    records.note(TourRecords.Kind.OWNER, saved.getId());
    return saved;
  }

  private Customer createCustomer() {
    Customer customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null,
                    "Erika",
                    "Kunde",
                    "12345",
                    "Teststadt",
                    "Hauptstr.",
                    5,
                    "0123",
                    "e@k.test",
                    "",
                    "",
                    null));
    records.note(TourRecords.Kind.CUSTOMER, customer.getId());
    return customer;
  }

  private Article createArticle() {
    Article article =
        new Article(
            0,
            "Heizkörper",
            new BigDecimal("80.00"),
            new BigDecimal("180.00"),
            "Stk",
            "",
            "Typ 22");
    Article saved = TestWiring.articleRepository().save(article);
    records.note(TourRecords.Kind.ARTICLE, saved.getId());
    return saved;
  }

  private Service createService(int articleId) {
    Service service =
        new Service(0, "Montage", articleId, "Einbau", new BigDecimal("85.00"), "Std", "");
    Service saved = TestWiring.serviceRepository().save(service);
    records.note(TourRecords.Kind.SERVICE, saved.getId());
    return saved;
  }

  private InvoiceDto createDocument(int typeId, int customerId, int articleId) {
    InvoiceItemDto line =
        new InvoiceItemDto(
            null,
            null,
            "article",
            articleId,
            "Heizkörper",
            "Typ 22",
            "Stk",
            BigDecimal.ONE,
            new BigDecimal("180.00"),
            null,
            null,
            List.of(),
            new BigDecimal("19"));
    InvoiceDto dto =
        new InvoiceDto(
            null,
            customerId,
            null,
            null,
            null,
            LocalDate.now(),
            LocalDate.now().plusDays(14),
            null,
            new BigDecimal("19"),
            null,
            null,
            null,
            null,
            typeId,
            List.of(line),
            false,
            LocalDate.now(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    InvoiceDto created = invoiceController.createInvoice(dto);
    records.note(TourRecords.Kind.DOCUMENT, created.id());
    return created;
  }

  @Test
  void deletesConvertedOfferDraftInvoiceServiceArticleCustomerAndOwnerInOneTransaction() {
    Owner owner = createOwner();
    Customer customer = createCustomer();
    Article article = createArticle();
    Service service = createService(article.getId());

    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    InvoiceDto draftInvoice =
        createDocument(DocumentType.INVOICE, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.CONVERTED, null, draftInvoice.id()));

    TourCleanupResult result =
        cleanupController.cleanup(
            new TourCleanupRequest(
                draftInvoice.id(),
                offer.id(),
                service.getId(),
                article.getId(),
                customer.getId(),
                owner.getId()));

    assertEquals(new TourCleanupResult(true, true, true, true, true, true), result);
    assertNull(TestWiring.invoiceRepository().findById(draftInvoice.id()));
    assertNull(TestWiring.invoiceRepository().findById(offer.id()));
    assertNull(TestWiring.serviceRepository().findById(service.getId()));
    assertNull(TestWiring.articleRepository().findById(article.getId()));
    assertNull(TestWiring.customerRepository().findById(customer.getId()));
    assertNull(TestWiring.ownerRepository().findById(owner.getId()));
    assertTrue(TestWiring.historyRepository().findByInvoiceId(offer.id()).isEmpty());
    assertTrue(TestWiring.historyRepository().findByInvoiceId(draftInvoice.id()).isEmpty());
  }

  @Test
  void keepsOwnerWhenNotSelectedAndSkipsCustomerWhileDocumentsRemain() {
    Owner owner = createOwner();
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());

    TourCleanupResult result =
        cleanupController.cleanup(
            new TourCleanupRequest(null, null, null, article.getId(), customer.getId(), null));

    assertTrue(result.article());
    assertFalse(result.customer());
    assertFalse(result.owner());
    assertNotNull(TestWiring.ownerRepository().findById(owner.getId()));
    assertNotNull(TestWiring.customerRepository().findById(customer.getId()));
    assertNotNull(TestWiring.invoiceRepository().findById(offer.id()));
  }

  @Test
  void refusesCleanupIfInvoiceWasAlreadyIssuedAndRollsBackEverything() {
    createOwner();
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    InvoiceDto invoice = createDocument(DocumentType.INVOICE, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.CONVERTED, null, invoice.id()));
    invoiceController.updateInvoiceStatus(
        invoice.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));

    assertThrows(
        DocumentStateException.class,
        () ->
            cleanupController.cleanup(
                new TourCleanupRequest(
                    invoice.id(), offer.id(), null, article.getId(), customer.getId(), null)));

    assertNotNull(TestWiring.invoiceRepository().findById(invoice.id()));
    assertNotNull(TestWiring.invoiceRepository().findById(offer.id()));
    assertNotNull(TestWiring.articleRepository().findById(article.getId()));
  }

  @Test
  void deletesNonConvertedOfferWithoutError() {
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());

    TourCleanupResult result =
        cleanupController.cleanup(
            new TourCleanupRequest(
                null, offer.id(), null, article.getId(), customer.getId(), null));

    assertEquals(new TourCleanupResult(false, true, false, true, true, false), result);
    assertNull(TestWiring.invoiceRepository().findById(offer.id()));
    assertNull(TestWiring.customerRepository().findById(customer.getId()));
  }

  @Test
  void refusesCleanupIfOfferWasAlreadyEmailed() {
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    TestWiring.historyRepository()
        .log(
            offer.id(),
            de.billery.repository.DocumentHistoryRepository.ACTION_MAIL_SENT,
            "An e@k.test");

    assertThrows(
        DocumentStateException.class,
        () ->
            cleanupController.cleanup(
                new TourCleanupRequest(
                    null, offer.id(), null, article.getId(), customer.getId(), null)));

    assertNotNull(TestWiring.invoiceRepository().findById(offer.id()));
    assertNotNull(TestWiring.articleRepository().findById(article.getId()));
  }

  /** The probe of the review: a sent and accepted offer the walkthrough did not create. */
  @Test
  void neverDeletesAnOfferTheWalkthroughDidNotCreate() {
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    records.forget(TourRecords.Kind.DOCUMENT, offer.id());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    assertThrows(
        DocumentStateException.class,
        () -> invoiceController.deleteInvoice(offer.id()),
        "the normal endpoint refuses it");

    TourCleanupResult result =
        cleanupController.cleanup(new TourCleanupRequest(null, offer.id(), null, null, null, null));

    assertFalse(result.offer());
    assertNotNull(TestWiring.invoiceRepository().findById(offer.id()));
    assertFalse(TestWiring.historyRepository().findByInvoiceId(offer.id()).isEmpty());
  }

  @Test
  void ignoresCatalogCustomerOwnerAndDraftsTheWalkthroughDidNotCreate() {
    Owner owner = createOwner();
    Customer customer = createCustomer();
    Article article = createArticle();
    Service service = createService(article.getId());
    InvoiceDto draft = createDocument(DocumentType.INVOICE, customer.getId(), article.getId());
    records.forget(TourRecords.Kind.OWNER, owner.getId());
    records.forget(TourRecords.Kind.CUSTOMER, customer.getId());
    records.forget(TourRecords.Kind.ARTICLE, article.getId());
    records.forget(TourRecords.Kind.SERVICE, service.getId());
    records.forget(TourRecords.Kind.DOCUMENT, draft.id());

    TourCleanupResult result =
        cleanupController.cleanup(
            new TourCleanupRequest(
                draft.id(),
                null,
                service.getId(),
                article.getId(),
                customer.getId(),
                owner.getId()));

    assertEquals(new TourCleanupResult(false, false, false, false, false, false), result);
    assertNotNull(TestWiring.invoiceRepository().findById(draft.id()));
    assertNotNull(TestWiring.serviceRepository().findById(service.getId()));
    assertNotNull(TestWiring.articleRepository().findById(article.getId()));
    assertNotNull(TestWiring.customerRepository().findById(customer.getId()));
    assertNotNull(TestWiring.ownerRepository().findById(owner.getId()));
  }

  @Test
  void keepsTheWalkthroughsAcceptedOfferAndAConvertedOneWithoutItsInvoice() {
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto accepted = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        accepted.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    InvoiceDto converted = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        converted.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    InvoiceDto draft = createDocument(DocumentType.INVOICE, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        converted.id(), new StatusChangeRequest(DocumentStatus.CONVERTED, null, draft.id()));

    assertFalse(
        cleanupController
            .cleanup(new TourCleanupRequest(null, accepted.id(), null, null, null, null))
            .offer(),
        "accepted, not converted: a business record, kept");
    assertFalse(
        cleanupController
            .cleanup(new TourCleanupRequest(null, converted.id(), null, null, null, null))
            .offer(),
        "converted: only together with its invoice draft");
    assertNotNull(TestWiring.invoiceRepository().findById(accepted.id()));
    assertNotNull(TestWiring.invoiceRepository().findById(converted.id()));
  }

  @Test
  void forgetsWhatItDeleted() {
    Article article = createArticle();
    cleanupController.cleanup(
        new TourCleanupRequest(null, null, null, article.getId(), null, null));
    assertFalse(records.contains(TourRecords.Kind.ARTICLE, article.getId()));
  }

  /** The guard the cleanup deletes through: a status changed since the check keeps the row. */
  @Test
  void deletesADocumentOnlyWhileItKeepsTheCheckedStatus() {
    Customer customer = createCustomer();
    Article article = createArticle();
    InvoiceDto offer = createDocument(DocumentType.OFFER, customer.getId(), article.getId());
    invoiceController.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));

    assertFalse(TestWiring.invoiceRepository().deleteIfStatus(offer.id(), DocumentStatus.DRAFT));
    assertNotNull(TestWiring.invoiceRepository().findById(offer.id()));
    TestWiring.historyRepository().deleteDraftHistory(offer.id());
    assertTrue(TestWiring.invoiceRepository().deleteIfStatus(offer.id(), DocumentStatus.SENT));
  }
}
