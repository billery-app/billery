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
    TourCleanupService service =
        new TourCleanupService(
            TestWiring.invoiceRepository(),
            TestWiring.historyRepository(),
            TestWiring.templateRepository(),
            TestWiring.serviceRepository(),
            TestWiring.articleRepository(),
            TestWiring.customerRepository(),
            TestWiring.ownerRepository(),
            TestWiring.transactions());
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
    return TestWiring.ownerRepository().save(owner);
  }

  private Customer createCustomer() {
    return TestWiring.customerController()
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
    return TestWiring.articleRepository().save(article);
  }

  private Service createService(int articleId) {
    Service service =
        new Service(0, "Montage", articleId, "Einbau", new BigDecimal("85.00"), "Std", "");
    return TestWiring.serviceRepository().save(service);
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
    return invoiceController.createInvoice(dto);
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
}
