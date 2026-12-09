package de.billery.document;

/** Ids of the {@code document_type} lookup table. */
public final class DocumentType {

  /** Rechnung. */
  public static final int INVOICE = 1;

  /** Angebot. */
  public static final int OFFER = 2;

  /** Kostenberechnung / Kostenvoranschlag. */
  public static final int COST_CALCULATION = 3;

  /** Teilrechnung. */
  public static final int PARTED_INVOICE = 4;

  /** Schluss-/Endrechnung. */
  public static final int FINAL_INVOICE = 5;

  /** Stornorechnung: cancels an issued invoice; its amounts count negatively. */
  public static final int CREDIT_NOTE = 6;

  /**
   * Zahlungserinnerung or Mahnung (#70): refers to an overdue invoice, has no number of its own, is
   * created issued and frozen, and is no bookkeeping record (no payments, statistics or e-invoice).
   */
  public static final int DUNNING = 7;

  private DocumentType() {}

  /**
   * Tells whether documents of this type are invoices in the tax sense (§14 UStG): they get their
   * number when issued, are immutable afterwards, carry payments and are cancelled by a credit
   * note.
   *
   * @param documentTypeId the type
   * @return {@code true} for invoice, part invoice and final invoice
   */
  public static boolean isInvoice(int documentTypeId) {
    return documentTypeId == INVOICE
        || documentTypeId == PARTED_INVOICE
        || documentTypeId == FINAL_INVOICE;
  }

  /**
   * Tells whether documents of this type are bookkeeping records that must never be changed or
   * deleted once issued: the invoice types and credit notes.
   *
   * @param documentTypeId the type
   * @return {@code true} for invoice types and credit notes
   */
  public static boolean isBookkeepingRecord(int documentTypeId) {
    return isInvoice(documentTypeId) || documentTypeId == CREDIT_NOTE;
  }

  /**
   * Tells whether documents of this type can never change once issued: the bookkeeping records and
   * dunning letters, whose frozen HTML is what the customer received.
   *
   * @param documentTypeId the type
   * @return {@code true} for invoice types, credit notes and dunnings
   */
  public static boolean isFrozenOnceIssued(int documentTypeId) {
    return isBookkeepingRecord(documentTypeId) || documentTypeId == DUNNING;
  }
}
