package de.billery.document;

import de.billery.data.Invoice;

/**
 * The one deadline a document carries, by type (Prüfbericht F5):
 *
 * <ul>
 *   <li>an offer: how long it is valid ({@code offer_valid_until}, "Gültig bis"); the "Abgelaufen"
 *       filter compares this date;
 *   <li>a cost calculation: none, it is a non-binding estimate;
 *   <li>every other document: its payment deadline ({@code due_date}, "Fällig am").
 * </ul>
 *
 * <p>Offers stored before 0.5 kept their validity in {@code due_date}; {@code
 * V11__offer_valid_until.sql} copied it, and {@code due_date} of an offer is no longer read.
 */
public final class DocumentDeadline {

  private DocumentDeadline() {}

  /**
   * @param documentTypeId the document type
   * @return whether the type has a payment deadline
   */
  public static boolean hasDueDate(int documentTypeId) {
    return documentTypeId != DocumentType.OFFER && documentTypeId != DocumentType.COST_CALCULATION;
  }

  /**
   * Stores the deadline that fits the document's type and clears the other one.
   *
   * @param document the document, its type already set
   * @param dueDate the payment deadline (ISO, empty for none); kept only where the type has one
   * @param validUntil the validity (ISO, empty for none); kept only for an offer
   */
  public static void apply(Invoice document, String dueDate, String validUntil) {
    int type = document.getDocumentTypeId();
    document.setDueDate(hasDueDate(type) ? dueDate : "");
    document.setOfferValidUntil(type == DocumentType.OFFER ? validUntil : "");
  }

  /**
   * The deadline a list shows for a document: the due date, or the validity of an offer.
   *
   * @param documentTypeId the document type
   * @param dueDate its {@code due_date} (ISO or null)
   * @param validUntil its {@code offer_valid_until} (ISO or null)
   * @return the deadline (ISO), empty for a cost calculation or when none is set
   */
  public static String shown(int documentTypeId, String dueDate, String validUntil) {
    String date =
        documentTypeId == DocumentType.OFFER
            ? validUntil
            : hasDueDate(documentTypeId) ? dueDate : null;
    return date != null ? date : "";
  }

  /**
   * @param document a document
   * @return its payment deadline (ISO), empty for an offer or a cost calculation
   */
  public static String dueDate(Invoice document) {
    return hasDueDate(document.getDocumentTypeId()) ? document.getDueDate() : "";
  }

  /**
   * @param document a document
   * @return the validity of an offer (ISO), empty for any other document
   */
  public static String validUntil(Invoice document) {
    return document.getDocumentTypeId() == DocumentType.OFFER ? document.getOfferValidUntil() : "";
  }
}
