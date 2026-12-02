package de.billery.service;

import de.billery.api.dto.TourCleanupRequest;
import de.billery.api.dto.TourCleanupResult;
import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.ArticleRepository;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.InvoiceTemplateRepository;
import de.billery.repository.OwnerRepository;
import de.billery.repository.ServiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Permanently removes practice records created during the interactive onboarding tour in a single
 * transaction, while preserving every GoBD retention rule:
 *
 * <ul>
 *   <li>Issued invoices, partial/final invoices and credit notes can never be deleted (HTTP 409).
 *   <li>An offer that has already been converted into an <em>issued</em> invoice can never be
 *       deleted (HTTP 409).
 *   <li>A customer is only deleted when no documents remain for it.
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
   */
  public TourCleanupService(
      InvoiceRepository invoiceRepository,
      DocumentHistoryRepository historyRepository,
      InvoiceTemplateRepository templateRepository,
      ServiceRepository serviceRepository,
      ArticleRepository articleRepository,
      CustomerRepository customerRepository,
      OwnerRepository ownerRepository,
      TransactionTemplate transactions) {
    this.invoiceRepository = invoiceRepository;
    this.historyRepository = historyRepository;
    this.templateRepository = templateRepository;
    this.serviceRepository = serviceRepository;
    this.articleRepository = articleRepository;
    this.customerRepository = customerRepository;
    this.ownerRepository = ownerRepository;
    this.transactions = transactions;
  }

  /**
   * Deletes the requested tour practice records in foreign-key-safe order.
   *
   * @param request the optional IDs to remove
   * @return which records were deleted
   * @throws DocumentStateException if any requested document is an issued bookkeeping record or an
   *     offer linked to an issued invoice
   */
  public TourCleanupResult cleanup(TourCleanupRequest request) {
    if (request == null) {
      return new TourCleanupResult(false, false, false, false, false, false);
    }
    return transactions.execute(status -> doCleanup(request));
  }

  private TourCleanupResult doCleanup(TourCleanupRequest request) {
    Invoice invoice = findValid(request.invoiceId());
    if (invoice != null && invoice.getDocumentStatusId() != DocumentStatus.DRAFT) {
      throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
    }

    Invoice offer = findValid(request.offerId());
    if (offer != null) {
      if (DocumentType.isBookkeepingRecord(offer.getDocumentTypeId())) {
        throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
      }
      boolean emailed =
          historyRepository.findByInvoiceId(offer.getId()).stream()
              .anyMatch(entry -> DocumentHistoryRepository.ACTION_MAIL_SENT.equals(entry.action()));
      if (emailed) {
        throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
      }
      int targetId = offer.getConvertedToInvoiceId();
      if (targetId > 0) {
        Invoice target = invoiceRepository.findById(targetId);
        if (target != null && target.getDocumentStatusId() != DocumentStatus.DRAFT) {
          throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
        }
      }
    }

    boolean offerDeleted = false;
    if (offer != null) {
      invoiceRepository.clearConvertedLink(offer.getId());
      deleteDocumentAndClone(offer, false);
      offerDeleted = true;
    }

    boolean invoiceDeleted = false;
    if (invoice != null && (offer == null || invoice.getId() != offer.getId())) {
      deleteDocumentAndClone(invoice, true);
      invoiceDeleted = true;
    }

    boolean serviceDeleted = false;
    if (isPositive(request.serviceId())
        && serviceRepository.findById(request.serviceId()) != null) {
      serviceRepository.delete(request.serviceId());
      serviceDeleted = true;
    }

    boolean articleDeleted = false;
    if (isPositive(request.articleId())
        && articleRepository.findById(request.articleId()) != null) {
      articleRepository.delete(request.articleId());
      articleDeleted = true;
    }

    boolean customerDeleted = false;
    if (isPositive(request.customerId())
        && customerRepository.findById(request.customerId()) != null
        && invoiceRepository.findByCustomerId(request.customerId()).isEmpty()) {
      customerRepository.delete(request.customerId());
      customerDeleted = true;
    }

    boolean ownerDeleted = false;
    if (isPositive(request.ownerId()) && ownerRepository.findById(request.ownerId()) != null) {
      ownerRepository.delete(request.ownerId());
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

  private Invoice findValid(Integer id) {
    return isPositive(id) ? invoiceRepository.findById(id) : null;
  }

  private static boolean isPositive(Integer id) {
    return id != null && id > 0;
  }

  private void deleteDocumentAndClone(Invoice document, boolean requireDraft) {
    historyRepository.deleteDraftHistory(document.getId());
    if (requireDraft) {
      if (!invoiceRepository.deleteIfDraft(document.getId(), DocumentStatus.DRAFT)) {
        throw new DocumentStateException(ErrorCode.DELETE_NOT_DRAFT.with());
      }
    } else {
      invoiceRepository.delete(document.getId());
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
