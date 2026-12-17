package de.billery;

import de.billery.api.controller.ArticleController;
import de.billery.api.controller.CustomerController;
import de.billery.api.controller.EquipmentController;
import de.billery.api.controller.ExportController;
import de.billery.api.controller.InvoiceController;
import de.billery.api.controller.InvoiceTemplateController;
import de.billery.api.controller.OwnerController;
import de.billery.api.controller.SearchController;
import de.billery.api.controller.ServiceController;
import de.billery.config.DbConfig;
import de.billery.db.Database;
import de.billery.document.DocumentFileNames;
import de.billery.document.DocumentPdfService;
import de.billery.document.DocumentService;
import de.billery.document.DocumentSnapshots;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.InvoiceLifecycleService;
import de.billery.einvoice.EInvoiceService;
import de.billery.export.ExportRuns;
import de.billery.export.GobdExportService;
import de.billery.mail.CompanyMailSender;
import de.billery.mail.CredentialCipher;
import de.billery.mail.CustomerMailLimit;
import de.billery.mail.DocumentMailService;
import de.billery.mail.MailAccountService;
import de.billery.mail.MailHostPolicy;
import de.billery.mail.MailMetrics;
import de.billery.mail.MailTemplateService;
import de.billery.numbering.DocumentNumberService;
import de.billery.pdf.DunningRendering;
import de.billery.pdf.TemplateBasedPdfGenerator;
import de.billery.repository.ArticleRepository;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.DocumentNumberSeriesRepository;
import de.billery.repository.DunningRepository;
import de.billery.repository.EquipmentRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.InvoiceTemplateRepository;
import de.billery.repository.MailAccountRepository;
import de.billery.repository.OwnerRepository;
import de.billery.repository.PaymentRepository;
import de.billery.repository.ServiceRepository;
import de.billery.repository.UserSettingsRepository;
import de.billery.statistics.InvoiceStatisticsService;
import de.billery.storage.LocalFileStorage;
import de.billery.tenant.DefaultCurrentTenant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hand-written object graph for tests.
 *
 * <p>Tests run without a Spring context, so the constructor injection that Spring does in
 * production is mirrored here once. Every factory returns a fresh, fully wired instance; the
 * repositories are stateless, so sharing or not sharing them between instances makes no difference.
 * When a constructor signature changes, only this class has to follow.
 */
public final class TestWiring {

  private TestWiring() {}

  /**
   * Returns a transaction template configured like the application's ({@link
   * DbConfig#newTransactionManager}) on the DataSource {@link Database} currently uses.
   */
  public static TransactionTemplate transactions() {
    return new TransactionTemplate(DbConfig.newTransactionManager(Database.dataSource()));
  }

  /** Returns a JdbcClient on the DataSource {@link Database} currently uses. */
  public static JdbcClient jdbcClient() {
    return JdbcClient.create(Database.dataSource());
  }

  /** Returns a new {@link CustomerRepository}. */
  public static CustomerRepository customerRepository() {
    return new CustomerRepository(jdbcClient());
  }

  /** Returns a new {@link OwnerRepository}. */
  public static OwnerRepository ownerRepository() {
    return new OwnerRepository(jdbcClient());
  }

  /** The company's text snippet catalog. */
  public static de.billery.api.controller.TextSnippetController snippets() {
    return new de.billery.api.controller.TextSnippetController(
        new de.billery.repository.TextSnippetRepository(jdbcClient()));
  }

  /** The company's service packages (#143). */
  public static de.billery.repository.ServicePackageRepository servicePackageRepository() {
    return new de.billery.repository.ServicePackageRepository(jdbcClient(), transactions());
  }

  /** The service package endpoints (#143). */
  public static de.billery.api.controller.ServicePackageController packages() {
    return new de.billery.api.controller.ServicePackageController(servicePackageRepository());
  }

  /** Returns a new {@link ArticleRepository}. */
  public static ArticleRepository articleRepository() {
    return new ArticleRepository(jdbcClient());
  }

  /** Returns a new {@link ServiceRepository}. */
  public static ServiceRepository serviceRepository() {
    return new ServiceRepository(jdbcClient());
  }

  /** Returns a new {@link EquipmentRepository}. */
  public static EquipmentRepository equipmentRepository() {
    return new EquipmentRepository(jdbcClient());
  }

  /** Returns a new {@link InvoiceRepository}. */
  public static InvoiceRepository invoiceRepository() {
    return new InvoiceRepository(jdbcClient());
  }

  /** Returns a new {@link de.billery.repository.InvoiceItemRepository}. */
  public static de.billery.repository.InvoiceItemRepository invoiceItemRepository() {
    return new de.billery.repository.InvoiceItemRepository(jdbcClient());
  }

  /** Returns a new {@link de.billery.repository.InvoiceListRepository}. */
  public static de.billery.repository.InvoiceListRepository invoiceListRepository() {
    return new de.billery.repository.InvoiceListRepository(jdbcClient());
  }

  /** Returns a new {@link InvoiceTemplateRepository}. */
  public static InvoiceTemplateRepository templateRepository() {
    return new InvoiceTemplateRepository(jdbcClient());
  }

  /** Returns a new {@link PaymentRepository}. */
  public static PaymentRepository paymentRepository() {
    return new PaymentRepository(jdbcClient());
  }

  /** Returns a new {@link DocumentHistoryRepository}. */
  public static DocumentHistoryRepository historyRepository() {
    return new DocumentHistoryRepository(jdbcClient());
  }

  /** Returns a new {@link DocumentNumberSeriesRepository}. */
  public static DocumentNumberSeriesRepository seriesRepository() {
    return new DocumentNumberSeriesRepository(jdbcClient(), transactions());
  }

  /** Returns a new {@link UserSettingsRepository}. */
  public static UserSettingsRepository settingsRepository() {
    return new UserSettingsRepository(jdbcClient());
  }

  /** Returns a new {@link DocumentNumberService}. */
  public static DocumentNumberService documentNumberService() {
    return new DocumentNumberService(settingsRepository(), seriesRepository());
  }

  /** Returns a new {@link TemplateBasedPdfGenerator}. */
  public static TemplateBasedPdfGenerator pdfGenerator() {
    return new TemplateBasedPdfGenerator(
        customerRepository(),
        ownerRepository(),
        invoiceRepository(),
        invoiceItemRepository(),
        templateRepository(),
        new LocalFileStorage(),
        dunningRendering());
  }

  /** Returns a new {@link DunningRepository}. */
  public static DunningRepository dunningRepository() {
    return new DunningRepository(jdbcClient());
  }

  /** Returns a new {@link DunningRendering}. */
  public static DunningRendering dunningRendering() {
    return new DunningRendering(dunningRepository());
  }

  /** Returns a new {@link DocumentService}. */
  public static DocumentService documentService() {
    return new DocumentService(
        invoiceRepository(),
        invoiceItemRepository(),
        historyRepository(),
        ownerRepository(),
        documentNumberService(),
        new DocumentStrategyRegistry(),
        pdfGenerator(),
        transactions());
  }

  /** Returns a new {@link de.billery.repository.RecurringPlanRepository}. */
  public static de.billery.repository.RecurringPlanRepository recurringPlanRepository() {
    return new de.billery.repository.RecurringPlanRepository(jdbcClient());
  }

  /** Returns a new {@link de.billery.recurring.RecurringInvoiceService}. */
  public static de.billery.recurring.RecurringInvoiceService recurringInvoiceService() {
    return new de.billery.recurring.RecurringInvoiceService(
        recurringPlanRepository(), invoiceRepository(), documentService(), transactions());
  }

  /** Returns a new {@link InvoiceLifecycleService}. */
  public static InvoiceLifecycleService lifecycleService() {
    return new InvoiceLifecycleService(
        invoiceRepository(),
        invoiceItemRepository(),
        documentNumberService(),
        paymentRepository(),
        historyRepository(),
        templateRepository(),
        customerRepository(),
        ownerRepository(),
        documentSnapshots(),
        transactions());
  }

  /** Returns a new {@link de.billery.document.DunningService}. */
  public static de.billery.document.DunningService dunningService() {
    return new de.billery.document.DunningService(
        lifecycleService(),
        dunningRepository(),
        invoiceRepository(),
        documentSnapshots(),
        pdfGenerator(),
        customerRepository(),
        ownerRepository(),
        historyRepository(),
        transactions());
  }

  /** Returns a new {@link de.billery.api.controller.DunningController}. */
  public static de.billery.api.controller.DunningController dunningController() {
    return new de.billery.api.controller.DunningController(dunningService());
  }

  /** Returns a new {@link de.billery.document.DunningSettingsService}. */
  public static de.billery.document.DunningSettingsService dunningSettingsService() {
    return new de.billery.document.DunningSettingsService(settingsRepository(), transactions());
  }

  /** Returns a new {@link DocumentSnapshots}. */
  public static DocumentSnapshots documentSnapshots() {
    return new DocumentSnapshots(invoiceRepository(), pdfGenerator());
  }

  /** Returns a new {@link EInvoiceService}. */
  public static EInvoiceService eInvoiceService() {
    return new EInvoiceService(
        invoiceRepository(), invoiceItemRepository(), customerRepository(), ownerRepository());
  }

  /** Returns a new {@link GobdExportService}. */
  public static GobdExportService gobdExportService() {
    return new GobdExportService(
        invoiceRepository(),
        invoiceItemRepository(),
        paymentRepository(),
        historyRepository(),
        customerRepository(),
        eInvoiceService(),
        documentPdfService(),
        exportRuns());
  }

  /**
   * Returns a new {@link de.billery.portability.CompanyExportService}.
   *
   * @param storage where the uploaded files are read from
   * @param runs the export runs it shares (with a GoBD export, to test the slot)
   */
  public static de.billery.portability.CompanyExportService companyExportService(
      de.billery.storage.FileStorage storage, ExportRuns runs) {
    return new de.billery.portability.CompanyExportService(
        new de.billery.repository.CompanyDataRepository(jdbcClient()),
        storage,
        runs,
        new de.billery.config.AppVersion("1.2.3"));
  }

  /**
   * Returns a new {@link de.billery.portability.CompanyImportService}.
   *
   * @param storage where the imported files go
   */
  public static de.billery.portability.CompanyImportService companyImportService(
      de.billery.storage.FileStorage storage) {
    return new de.billery.portability.CompanyImportService(
        new de.billery.repository.CompanyImportRepository(jdbcClient()),
        settingsRepository(),
        historyRepository(),
        storage,
        transactions(),
        200L * 1024 * 1024);
  }

  /** Returns new {@link ExportRuns} (own slots, as each export service had before). */
  public static ExportRuns exportRuns() {
    return new ExportRuns(
        new de.billery.repository.ExportLockRepository(jdbcClient()),
        new DefaultCurrentTenant(),
        transactions());
  }

  /** Returns a new {@link DocumentPdfService}. */
  public static DocumentPdfService documentPdfService() {
    return new DocumentPdfService(pdfGenerator(), eInvoiceService());
  }

  /** Returns a new {@link InvoiceStatisticsService}. */
  public static InvoiceStatisticsService statisticsService() {
    return new InvoiceStatisticsService(
        invoiceRepository(), invoiceItemRepository(), invoiceListRepository(), articleRepository());
  }

  /** Billing on the same connection pool as the ordinary invoice lifecycle. */
  public static de.billery.document.BillingService billingService() {
    return new de.billery.document.BillingService(
        invoiceRepository(),
        invoiceItemRepository(),
        paymentRepository(),
        historyRepository(),
        documentService(),
        transactions());
  }

  /** Returns a new {@link InvoiceController}. */
  public static InvoiceController invoiceController() {
    return new InvoiceController(
        invoiceRepository(),
        documentFileNames(),
        historyRepository(),
        documentPdfService(),
        documentService(),
        lifecycleService(),
        eInvoiceService(),
        new DocumentStrategyRegistry(),
        documentNumberService(),
        statisticsService(),
        new de.billery.audit.NoActorNames(),
        invoiceDtoMapper());
  }

  /** Returns a new {@link de.billery.api.controller.InvoiceDtoMapper}. */
  public static de.billery.api.controller.InvoiceDtoMapper invoiceDtoMapper() {
    return new de.billery.api.controller.InvoiceDtoMapper(
        invoiceRepository(),
        invoiceItemRepository(),
        invoiceListRepository(),
        customerRepository(),
        paymentRepository(),
        dunningRepository(),
        lifecycleService());
  }

  /** Returns a new {@link de.billery.api.controller.DocumentConversionController}. */
  public static de.billery.api.controller.DocumentConversionController conversionController() {
    return new de.billery.api.controller.DocumentConversionController(
        new de.billery.document.OfferConversion(
            invoiceRepository(),
            paymentRepository(),
            historyRepository(),
            new DocumentStrategyRegistry(),
            documentService(),
            transactions()),
        new de.billery.document.DocumentRevision(
            invoiceRepository(),
            paymentRepository(),
            historyRepository(),
            new DocumentStrategyRegistry(),
            documentService(),
            transactions()),
        invoiceDtoMapper());
  }

  /** Returns a new customer-card controller (pages and figures of a customer's documents). */
  public static de.billery.api.controller.CustomerDocumentsController
      customerDocumentsController() {
    return new de.billery.api.controller.CustomerDocumentsController(
        customerRepository(),
        invoiceListRepository(),
        invoiceItemRepository(),
        paymentRepository(),
        invoiceDtoMapper());
  }

  /** Returns a new {@link DocumentFileNames}. */
  public static DocumentFileNames documentFileNames() {
    return new DocumentFileNames(new DocumentStrategyRegistry(), dunningRepository());
  }

  /** Returns a new {@link de.billery.numbering.NumberSchemeService}. */
  public static de.billery.numbering.NumberSchemeService numberSchemeService() {
    return new de.billery.numbering.NumberSchemeService(
        settingsRepository(), seriesRepository(), transactions());
  }

  /** Returns a new {@link de.billery.api.controller.PaymentController}. */
  public static de.billery.api.controller.PaymentController paymentController() {
    return new de.billery.api.controller.PaymentController(
        lifecycleService(), invoiceRepository(), paymentRepository());
  }

  /** Returns a new {@link InvoiceTemplateController}. */
  public static InvoiceTemplateController templateController() {
    return new InvoiceTemplateController(
        templateRepository(), invoiceRepository(), pdfGenerator(), transactions());
  }

  /** Returns a new {@link CustomerController}. */
  public static CustomerController customerController() {
    return new CustomerController(customerRepository(), invoiceRepository());
  }

  /** Returns a new {@link ArticleController}. */
  public static ArticleController articleController() {
    return new ArticleController(articleRepository());
  }

  /** Returns a new {@link ServiceController}. */
  public static ServiceController serviceController() {
    return new ServiceController(serviceRepository());
  }

  /** Returns a new {@link EquipmentController}. */
  public static EquipmentController equipmentController() {
    return new EquipmentController(equipmentRepository());
  }

  /** Returns a new {@link OwnerController}. */
  public static OwnerController ownerController() {
    return new OwnerController(ownerRepository());
  }

  /** Returns a new {@link SearchController}. */
  public static SearchController searchController() {
    return new SearchController(
        customerRepository(),
        articleRepository(),
        serviceRepository(),
        invoiceListRepository(),
        servicePackageRepository());
  }

  /** Returns a new {@link ExportController}. */
  public static ExportController exportController() {
    return new ExportController(gobdExportService(), new de.billery.audit.NoAuditTrail());
  }

  /** Returns a new {@link MailAccountRepository}. */
  public static MailAccountRepository mailAccountRepository() {
    return new MailAccountRepository(jdbcClient());
  }

  /** Returns a new {@link MailTemplateService}. */
  public static MailTemplateService mailTemplateService() {
    return new MailTemplateService(settingsRepository(), dunningRepository());
  }

  /**
   * Returns a new {@link CompanyMailSender}.
   *
   * @param cipher decrypts the passwords
   * @param policy which servers are allowed
   * @param metrics counts the mails
   */
  public static CompanyMailSender companyMailSender(
      CredentialCipher cipher, MailHostPolicy policy, MailMetrics metrics) {
    return new CompanyMailSender(cipher, policy, metrics);
  }

  /**
   * Returns a new {@link MailAccountService}.
   *
   * @param cipher encrypts the passwords
   * @param policy which servers are allowed
   * @param metrics counts the test mails
   */
  public static MailAccountService mailAccountService(
      CredentialCipher cipher, MailHostPolicy policy, MailMetrics metrics) {
    return new MailAccountService(
        mailAccountRepository(),
        cipher,
        policy,
        companyMailSender(cipher, policy, metrics),
        transactions());
  }

  /**
   * Returns a new {@link DocumentMailService}.
   *
   * @param sender delivers the mails
   * @param limit the daily limit
   * @param metrics counts unrecorded dispatches
   */
  public static DocumentMailService documentMailService(
      CompanyMailSender sender, CustomerMailLimit limit, MailMetrics metrics) {
    return documentMailService(sender, limit, metrics, historyRepository());
  }

  /**
   * Returns a new {@link DocumentMailService} with the given history (tests that make it fail).
   *
   * @param sender delivers the mails
   * @param limit the daily limit
   * @param metrics counts unrecorded dispatches
   * @param history the document history
   */
  public static DocumentMailService documentMailService(
      CompanyMailSender sender,
      CustomerMailLimit limit,
      MailMetrics metrics,
      DocumentHistoryRepository history) {
    return new DocumentMailService(
        invoiceRepository(),
        customerRepository(),
        mailAccountRepository(),
        mailTemplateService(),
        pdfGenerator(),
        documentPdfService(),
        eInvoiceService(),
        lifecycleService(),
        history,
        new DocumentStrategyRegistry(),
        documentFileNames(),
        sender,
        limit,
        metrics,
        transactions());
  }
}
