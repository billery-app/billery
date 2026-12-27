package de.billery.tour;

import de.billery.api.dto.TourCleanupRequest;
import de.billery.api.dto.TourCleanupResult;
import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.ArticleRepository;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.InvoiceTemplateRepository;
import de.billery.repository.OwnerRepository;
import de.billery.repository.ServiceRepository;
import de.billery.tenant.ManagerAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Permanently removes practice records created during the interactive onboarding tour in a single
 * transaction, while preserving every GoBD retention rule:
 *
 * <ul>
 *   <li>Only records the walkthrough itself created ({@link TourRecords}) are deleted; any other id
 *       in the request is ignored, so the endpoint deletes nothing the normal endpoints would
 *       refuse.
 *   <li>An offer goes only as a draft, or after its conversion together with its invoice draft.
 *   <li>Issued invoices, partial/final invoices and credit notes can never be deleted (HTTP 409).
 *   <li>An offer that has already been converted into an <em>issued</em> invoice can never be
 *       deleted (HTTP 409).
 *   <li>A customer is only deleted when no documents remain for it.
 *   <li>The company profile goes only for a user who manages it ({@link ManagerAccess}, HTTP 403).
 * </ul>
 */
@Service
public class TourCleanupService {

  private final InvoiceRepository invoiceRepository;
  private final DocumentHistoryRepository historyRepository;
  private final InvoiceTemplateRepository templateRepository;
  private final ServiceRepository serviceRepository;
  private final ArticleRepository articleRepository;
  private final CustomerRepository customerRepository;
  private final OwnerRepository ownerRepository;
  private final TransactionTemplate transactions;
  private final TourRecords records;
  private final ManagerAccess managers;

  /**
   * Creates the cleanup service.
   *
   * @param invoiceRepository document storage
   * @param historyRepository audit-trail entries of removed practice documents
   * @param templateRepository cleans up per-document template clones
   * @param serviceRepository catalog services
   * @param articleRepository catalog articles
   * @param customerRepository customers
   * @param ownerRepository company owners
   * @param transactions runs cleanup atomically
   * @param records what the walkthrough created; nothing else is ever deleted
   * @param managers decides who may delete the company profile
   */
  public TourCleanupService(
      InvoiceRepository invoiceRepository,
      DocumentHistoryRepository historyRepository,
      InvoiceTemplateRepository templateRepository,
      ServiceRepository serviceRepository,
      ArticleRepository articleRepository,
      CustomerRepository customerRepository,
      OwnerRepository ownerRepository,
      TransactionTemplate transactions,
      TourRecords records,
      ManagerAccess managers) {
    this.invoiceRepository = invoiceRepository;
    this.historyRepository = historyRepository;
    this.templateRepository = templateRepository;
    this.serviceRepository = serviceRepository;
    this.articleRepository = articleRepository;
    this.customerRepository = customerRepository;
    this.ownerRepository = ownerRepository;
    this.transactions = transactions;
    this.records = records;
    this.managers = managers;
  }

  /**
   * Deletes the requested tour practice records in foreign-key-safe order.
   *
   * @param request the optional IDs to remove
   * @return which records were deleted
   * @throws DocumentStateException if any requested document is an issued bookkeeping record or an
   *     offer linked to an issued invoice
   * @throws RuntimeException mapped to HTTP 403, with nothing deleted, if the company profile is
   *     requested by a user who may not manage it
   */
  public TourCleanupResult cleanup(TourCleanupRequest request) {
    if (request == null) {
      return new TourCleanupResult(false, false, false, false, false, false);
    }
    return transactions.execute(status -> doCleanup(request));
  }

  private TourCleanupResult doCleanup(TourCleanupRequest request) {
    Invoice invoice = tourDocument(request.invoiceId());
    if (invoice != null && invoice.getDocumentStatusId() != DocumentStatus.DRAFT) {
      throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
    }

    Invoice offer = tourDocument(request.offerId());
    boolean offerDeleted = false;
    if (offer != null && (invoice == null || offer.getId() != invoice.getId())) {
      if (DocumentType.isBookkeepingRecord(offer.getDocumentTypeId())) {
        throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
      }
      boolean emailed =
          historyRepository.findByInvoiceId(offer.getId()).stream()
              .anyMatch(entry -> DocumentHistoryRepository.ACTION_MAIL_SENT.equals(entry.action()));
      if (emailed) {
        throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
      }
      if (offerMayGo(offer, invoice)) {
        invoiceRepository.clearConvertedLink(offer.getId());
        deleteDocumentAndClone(offer);
        records.forget(TourRecords.Kind.DOCUMENT, offer.getId());
        offerDeleted = true;
      }
    }

    boolean invoiceDeleted = false;
    if (invoice != null) {
      // atomic: refuses (and rolls the offer back) if the draft was issued in the meantime
      deleteDocumentAndClone(invoice);
      records.forget(TourRecords.Kind.DOCUMENT, invoice.getId());
      invoiceDeleted = true;
    }

    boolean serviceDeleted = false;
    if (records.contains(TourRecords.Kind.SERVICE, request.serviceId())
        && serviceRepository.findById(request.serviceId()) != null) {
      serviceRepository.delete(request.serviceId());
      records.forget(TourRecords.Kind.SERVICE, request.serviceId());
      serviceDeleted = true;
    }

    boolean articleDeleted = false;
    if (records.contains(TourRecords.Kind.ARTICLE, request.articleId())
        && articleRepository.findById(request.articleId()) != null) {
      articleRepository.delete(request.articleId());
      records.forget(TourRecords.Kind.ARTICLE, request.articleId());
      articleDeleted = true;
    }

    boolean customerDeleted = false;
    if (records.contains(TourRecords.Kind.CUSTOMER, request.customerId())
        && customerRepository.findById(request.customerId()) != null
        && invoiceRepository.findByCustomerId(request.customerId()).isEmpty()) {
      customerRepository.delete(request.customerId());
      records.forget(TourRecords.Kind.CUSTOMER, request.customerId());
      customerDeleted = true;
    }

    boolean ownerDeleted = false;
    if (records.contains(TourRecords.Kind.OWNER, request.ownerId())
        && ownerRepository.findById(request.ownerId()) != null) {
      managers.requireCompanyProfile(); // a refusal rolls the whole cleanup back
      ownerRepository.delete(request.ownerId());
      records.forget(TourRecords.Kind.OWNER, request.ownerId());
      ownerDeleted = true;
    }

    return new TourCleanupResult(
        invoiceDeleted,
        offerDeleted,
        serviceDeleted,
        articleDeleted,
        customerDeleted,
        ownerDeleted);
  }

  /**
   * Whether the walkthrough's offer may be deleted: as a draft, or after its conversion together
   * with the invoice draft it became (deleted in the same transaction, which refuses if that
   * invoice was issued meanwhile). An offer that was sent, accepted without conversion or converted
   * into another document stays.
   */
  private static boolean offerMayGo(Invoice offer, Invoice invoice) {
    if (offer.getDocumentStatusId() == DocumentStatus.DRAFT) {
      return true;
    }
    return offer.getDocumentStatusId() == DocumentStatus.CONVERTED
        && invoice != null
        && offer.getConvertedToInvoiceId() == invoice.getId();
  }

  /** A document the walkthrough created, or {@code null} for any other id. */
  private Invoice tourDocument(Integer id) {
    return records.contains(TourRecords.Kind.DOCUMENT, id) ? invoiceRepository.findById(id) : null;
  }

  /**
   * Deletes a document only while it still has the status the checks above saw (one conditional
   * statement), so a concurrent send, acceptance or issue makes the whole cleanup refuse and roll
   * back instead of deleting a document that has meanwhile become a business record.
   */
  private void deleteDocumentAndClone(Invoice document) {
    historyRepository.deleteDraftHistory(document.getId());
    if (!invoiceRepository.deleteIfStatus(document.getId(), document.getDocumentStatusId())) {
      throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
    }
    Integer templateId = document.getTemplateId();
    if (templateId != null) {
      InvoiceTemplate template = templateRepository.findById(templateId);
      if (template != null && template.isDocumentSpecific()) {
        templateRepository.delete(templateId);
      }
    }
  }
}
