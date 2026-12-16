package de.billery.document;

import de.billery.api.dto.InvoiceDto;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.Invoice;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Edits an offer or a cost calculation that has left the draft stage: its changed content becomes
 * the next version ({@code AN-2026-007/2}, a draft) and the edited one is cancelled, in one
 * transaction with the edited row locked. The editor did this in two requests, cancel first: when
 * the second failed, the offer was cancelled and had no new version. A repeated request finds the
 * edited one cancelled and is refused (409), so a double click gives one version.
 */
@Service
public class DocumentRevision {

  private final InvoiceRepository invoices;
  private final PaymentRepository locks;
  private final DocumentHistoryRepository history;
  private final DocumentStrategyRegistry registry;
  private final DocumentService documents;
  private final TransactionTemplate transactions;

  /**
   * @param invoices reads the edited document and cancels it
   * @param locks locks its row ({@code SELECT … FOR UPDATE})
   * @param history the audit trail
   * @param registry which status changes a document type allows
   * @param documents creates the new version ({@link DocumentService#createDocument})
   * @param transactions runs both as one transaction
   */
  public DocumentRevision(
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
   * Makes the edited content the next version and cancels the edited document.
   *
   * @param sourceId the offer or cost calculation that was edited
   * @param edited its content as the editor sends it
   * @return the new version (a draft)
   * @throws DocumentNotFoundException if the document does not exist
   * @throws DocumentStateException (409) for a draft (edited in place), another document type, or a
   *     document that cannot be cancelled any more
   */
  public Invoice revise(int sourceId, InvoiceDto edited) {
    return transactions.execute(status -> doRevise(sourceId, edited));
  }

  private Invoice doRevise(int sourceId, InvoiceDto edited) {
    locks.lockInvoice(sourceId);
    Invoice source = invoices.findById(sourceId);
    if (source == null) {
      throw new DocumentNotFoundException(sourceId);
    }
    int type = source.getDocumentTypeId();
    int current = source.getDocumentStatusId();
    boolean versioned = type == DocumentType.OFFER || type == DocumentType.COST_CALCULATION;
    if (!versioned
        || current == DocumentStatus.DRAFT
        || !registry.getStrategy(type).isValidTransition(current, DocumentStatus.CANCELLED)) {
      throw new DocumentStateException(RequestErrorCode.REVISION_REFUSED.with());
    }
    String number = source.getDocumentNumber();
    int slash = number.indexOf('/');
    String base = slash < 0 ? number : number.substring(0, slash);
    Invoice next = documents.createDocument(edited.asNextVersionOf(base, type));
    invoices.updateStatus(sourceId, DocumentStatus.CANCELLED, null);
    history.log(
        sourceId,
        DocumentHistoryRepository.ACTION_STATUS_CHANGED,
        DocumentStatus.transitionNote(current, DocumentStatus.CANCELLED)
            + " (neue Version "
            + next.getDocumentNumber()
            + ")");
    return next;
  }
}
