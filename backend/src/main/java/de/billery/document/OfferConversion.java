package de.billery.document;

import de.billery.api.error.RequestErrorCode;
import de.billery.data.Invoice;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import java.time.LocalDate;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns an accepted offer into an invoice draft, or a cost calculation into an offer, as one
 * operation (Prüfbericht F1 / F2): the new draft carries the source's items, customer, service
 * period, notes, tax treatment and exemption reason; the source becomes "Umgewandelt", linked to
 * it, with a history entry. All of it in one transaction with the source row locked, so a repeated
 * or parallel request after a lost answer gets the same draft instead of a second one.
 */
@Service
public class OfferConversion {

  private final InvoiceRepository invoices;
  private final PaymentRepository locks;
  private final DocumentHistoryRepository history;
  private final DocumentStrategyRegistry registry;
  private final DocumentService documents;
  private final TransactionTemplate transactions;

  /**
   * @param invoices reads and updates the documents
   * @param locks locks the source row ({@code SELECT … FOR UPDATE})
   * @param history the audit trail
   * @param registry which status changes a document type allows
   * @param documents copies the source ({@link DocumentCopier})
   * @param transactions runs the conversion as one transaction
   */
  public OfferConversion(
      InvoiceRepository invoices,
      PaymentRepository locks,
      DocumentHistoryRepository history,
      DocumentStrategyRegistry registry,
      DocumentService documents,
      TransactionTemplate transactions) {
    this.invoices = invoices;
    this.locks = locks;
    this.history = history;
    this.registry = registry;
    this.documents = documents;
    this.transactions = transactions;
  }

  /**
   * Converts a document.
   *
   * @param sourceId the offer or cost calculation
   * @param invoiceDate the new document's date
   * @param dueDate its due date, or null for none
   * @return the new draft; the same one again when the source was converted already
   * @throws DocumentNotFoundException if the source does not exist
   * @throws DocumentStateException (409) if the source cannot be converted
   */
  public Invoice convert(int sourceId, LocalDate invoiceDate, LocalDate dueDate) {
    return transactions.execute(status -> doConvert(sourceId, invoiceDate, dueDate));
  }

  private Invoice doConvert(int sourceId, LocalDate invoiceDate, LocalDate dueDate) {
    locks.lockInvoice(sourceId);
    Invoice source = invoices.findById(sourceId);
    if (source == null) {
      throw new DocumentNotFoundException(sourceId);
    }
    BillingLifecycle.requireIndependent(invoices, source);
    int target = targetType(source.getDocumentTypeId());
    if (source.getDocumentStatusId() == DocumentStatus.CONVERTED) {
      Invoice done = invoices.findById(source.getConvertedToInvoiceId());
      if (done != null) {
        return done; // a repeated request after a lost answer
      }
    }
    int current = source.getDocumentStatusId();
    if (!registry
        .getStrategy(source.getDocumentTypeId())
        .isValidTransition(current, DocumentStatus.CONVERTED)) {
      throw new DocumentStateException(RequestErrorCode.CONVERSION_REFUSED.with());
    }
    Invoice draft =
        documents.copier.copy(
            source,
            new DocumentCopier.Copy(
                invoiceDate.toString(),
                dueDate == null ? "" : dueDate.toString(),
                source.getWorkStartDate(),
                source.getWorkEndDate(),
                UnaryOperator.identity(),
                "Aus " + source.getFormattedInvoiceNumber()),
            target);
    invoices.updateStatus(sourceId, DocumentStatus.CONVERTED, null);
    invoices.setConvertedToInvoiceId(sourceId, draft.getId());
    history.log(
        sourceId,
        DocumentHistoryRepository.ACTION_STATUS_CHANGED,
        DocumentStatus.transitionNote(current, DocumentStatus.CONVERTED));
    return draft;
  }

  /** An offer becomes an invoice, a cost calculation an offer; nothing else converts. */
  private static int targetType(int sourceType) {
    if (sourceType == DocumentType.OFFER) {
      return DocumentType.INVOICE;
    }
    if (sourceType == DocumentType.COST_CALCULATION) {
      return DocumentType.OFFER;
    }
    throw new DocumentStateException(RequestErrorCode.CONVERSION_REFUSED.with());
  }
}
