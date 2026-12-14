package de.billery.document;

import de.billery.api.error.DunningErrorCode;
import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;

/**
 * Rules for the documents that only arise from another one: a credit note from cancelling an
 * invoice, a dunning letter from an overdue invoice (#70). Neither is created by hand, edited or
 * duplicated. Each rule throws {@link DocumentStateException} (HTTP 409).
 */
final class DerivedDocuments {

  private DerivedDocuments() {}

  /**
   * @param documentTypeId the type of a document about to be created by hand
   * @throws DocumentStateException for a credit note or a dunning
   */
  static void requireCreatableByHand(int documentTypeId) {
    if (documentTypeId == DocumentType.PARTED_INVOICE
        || documentTypeId == DocumentType.FINAL_INVOICE) {
      throw new DocumentStateException(de.billery.api.error.RequestErrorCode.BILLING_LOCKED.with());
    }
    if (documentTypeId == DocumentType.CREDIT_NOTE) {
      throw new DocumentStateException(ErrorCode.CREDIT_NOTE_ONLY_BY_CANCEL.with());
    }
    if (documentTypeId == DocumentType.DUNNING) {
      throw new DocumentStateException(DunningErrorCode.ONLY_FROM_INVOICE.with());
    }
  }

  /**
   * @param existing a document about to be edited
   * @throws DocumentStateException for a dunning (issued documents of the invoice types are refused
   *     by the caller)
   */
  static void requireEditable(Invoice existing) {
    if (existing.getDocumentTypeId() == DocumentType.DUNNING) {
      throw new DocumentStateException(DunningErrorCode.IMMUTABLE.with());
    }
  }

  /**
   * @param source a document about to be duplicated
   * @throws DocumentStateException for a credit note or a dunning
   */
  static void requireClonable(Invoice source) {
    if (source.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      throw new DocumentStateException(ErrorCode.CREDIT_NOTE_NOT_CLONABLE.with());
    }
    if (source.getBilling() != null) {
      throw new DocumentStateException(de.billery.api.error.RequestErrorCode.BILLING_LOCKED.with());
    }
    if (source.getDocumentTypeId() == DocumentType.DUNNING) {
      throw new DocumentStateException(DunningErrorCode.NOT_CLONABLE.with());
    }
  }
}
