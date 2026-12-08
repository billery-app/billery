package de.billery;

import de.billery.api.controller.ArticleController;
import de.billery.api.controller.CustomerController;
import de.billery.api.controller.EquipmentController;
import de.billery.api.controller.ExportController;
import de.billery.api.controller.InvoiceController;
import de.billery.api.controller.InvoiceDtoAssembler;
import de.billery.api.controller.InvoiceTemplateController;
import de.billery.api.controller.OwnerController;
import de.billery.api.controller.SearchController;
import de.billery.api.controller.ServiceController;
import de.billery.config.DbConfig;
import de.billery.data.Database;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.mail.CompanyMailSender;
import de.billery.mail.CredentialCipher;
import de.billery.mail.CustomerMailLimit;
import de.billery.mail.MailHostPolicy;
import de.billery.mail.MailMetrics;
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
import de.billery.service.DocumentFileNames;
import de.billery.service.DocumentMailService;
import de.billery.service.DocumentNumberService;
import de.billery.service.DocumentPdfService;
import de.billery.service.DocumentService;
import de.billery.service.DocumentSnapshots;
import de.billery.service.EInvoiceService;
import de.billery.service.GobdExportService;
import de.billery.service.InvoiceLifecycleService;
import de.billery.service.MailAccountService;
import de.billery.service.MailTemplateService;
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
        historyRepository(),
        ownerRepository(),
        documentNumberService(),
        new DocumentStrategyRegistry(),
        pdfGenerator(),
        transactions());
  }

  /** Returns a new {@link InvoiceLifecycleService}. */
  public static InvoiceLifecycleService lifecycleService() {
    return new InvoiceLifecycleService(
        invoiceRepository(),
        documentNumberService(),
        paymentRepository(),
        historyRepository(),
        templateRepository(),
        customerRepository(),
        ownerRepository(),
        documentSnapshots(),
        transactions());
  }

  /** Returns a new {@link de.billery.service.DunningService}. */
  public static de.billery.service.DunningService dunningService() {
    return new de.billery.service.DunningService(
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

  /** Returns a new {@link de.billery.service.DunningSettingsService}. */
  public static de.billery.service.DunningSettingsService dunningSettingsService() {
    return new de.billery.service.DunningSettingsService(settingsRepository(), transactions());
  }

  /** Returns a new {@link DocumentSnapshots}. */
  public static DocumentSnapshots documentSnapshots() {
    return new DocumentSnapshots(invoiceRepository(), pdfGenerator());
  }

  /** Returns a new {@link EInvoiceService}. */
  public static EInvoiceService eInvoiceService() {
    return new EInvoiceService(invoiceRepository(), customerRepository(), ownerRepository());
  }

  /** Returns a new {@link GobdExportService}. */
  public static GobdExportService gobdExportService() {
    return new GobdExportService(
        invoiceRepository(),
        paymentRepository(),
        historyRepository(),
        customerRepository(),
        eInvoiceService(),
        documentPdfService(),
        new DefaultCurrentTenant(),
        transactions());
  }

  /** Returns a new {@link DocumentPdfService}. */
  public static DocumentPdfService documentPdfService() {
    return new DocumentPdfService(pdfGenerator(), eInvoiceService());
  }

  /** Returns a new {@link InvoiceStatisticsService}. */
  public static InvoiceStatisticsService statisticsService() {
    return new InvoiceStatisticsService(invoiceRepository(), articleRepository());
  }

  /** Returns a new {@link InvoiceController}. */
  public static InvoiceController invoiceController() {
    return new InvoiceController(
        invoiceRepository(),
        invoiceDtoAssembler(),
        documentFileNames(),
        historyRepository(),
        documentPdfService(),
        documentService(),
        lifecycleService(),
        eInvoiceService(),
        new DocumentStrategyRegistry(),
        seriesRepository(),
        settingsRepository(),
        statisticsService(),
        new de.billery.service.NoActorNames());
  }

  /** Returns a new {@link InvoiceDtoAssembler}. */
  public static InvoiceDtoAssembler invoiceDtoAssembler() {
    return new InvoiceDtoAssembler(
        invoiceRepository(),
        customerRepository(),
        paymentRepository(),
        dunningRepository(),
        lifecycleService());
  }

  /** Returns a new {@link DocumentFileNames}. */
  public static DocumentFileNames documentFileNames() {
    return new DocumentFileNames(new DocumentStrategyRegistry(), dunningRepository());
  }

  /** Returns a new {@link de.billery.numbering.NumberPrefixService}. */
  public static de.billery.numbering.NumberPrefixService numberPrefixService() {
    return new de.billery.numbering.NumberPrefixService(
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
        customerRepository(), articleRepository(), serviceRepository(), invoiceRepository());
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
