package de.billery.data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A document of the {@code invoice} table: invoice, offer, cost calculation, partial and final
 * invoice, credit note or dunning letter ({@code documentTypeId}). Dates are ISO strings, empty
 * when unset; money is {@link BigDecimal}; the VAT rate is a percentage.
 *
 * <p>A new document starts from the default constructor and its setters; a derived one from {@link
 * #copy()}. There are no positional constructors: with 30 fields they were unreadable and lost
 * every field added after them.
 */
public class Invoice {

  /** Shown instead of a document number while an invoice is still a draft. */
  public static final String DRAFT_LABEL = "ENTWURF";

  private int id;
  private int customerId;
  private String invoiceDate = "";
  private String dueDate = "";
  private BigDecimal totalPrice;

  /** Default VAT rate in percent (19 means 19 %); stored as a fraction in the database. */
  private BigDecimal taxRate;

  private String paidDate = "";
  private String notes = "";

  // === v2 fields ===
  private String documentNumber = "";
  private int version;
  private int latest;
  private int versionGroupId;
  private int documentTypeId;
  private int documentStatusId;
  private String workStartDate = "";
  private String workEndDate = "";
  private int parentInvoiceId;
  private BillingSnapshot billing;
  private int periodId;
  private int convertedToInvoiceId;
  private String offerValidUntil = "";
  private String costCalculationBasis = "";
  private String termsAndConditions = "";
  private int archived;
  private String renderedHtml = "";
  private Integer templateId;
  private int cancelsInvoiceId;
  private String taxTreatment = "STANDARD";
  private String taxExemptionReason = "";
  private String partySnapshot = "";
  private BigDecimal cashDiscountPercent;
  private Integer cashDiscountDays;

  /** Tax of the rendered document as computed by {@code VatCalculator}; not persisted. */
  private BigDecimal computedTaxAmount;

  public Invoice() {
    this.totalPrice = BigDecimal.ZERO;
    this.taxRate = BigDecimal.valueOf(19);
    this.version = 1;
    this.latest = 1;
    this.documentTypeId = 1;
    this.documentStatusId = 1;
  }

  /**
   * A complete copy of this document, every field included. Code that derives a document (a render
   * copy, a credit note, the update of a draft) starts from it and changes what differs, so no
   * field is lost on the way; the telescoping constructors that did this once dropped the tax
   * treatment of credit notes (#84).
   *
   * @return the copy; changing it leaves this document as it is
   */
  public Invoice copy() {
    Invoice copy = new Invoice();
    copy.id = id;
    copy.customerId = customerId;
    copy.invoiceDate = invoiceDate;
    copy.dueDate = dueDate;
    copy.totalPrice = totalPrice;
    copy.taxRate = taxRate;
    copy.paidDate = paidDate;
    copy.notes = notes;
    copy.documentNumber = documentNumber;
    copy.version = version;
    copy.latest = latest;
    copy.versionGroupId = versionGroupId;
    copy.documentTypeId = documentTypeId;
    copy.documentStatusId = documentStatusId;
    copy.workStartDate = workStartDate;
    copy.workEndDate = workEndDate;
    copy.parentInvoiceId = parentInvoiceId;
    copy.billing = billing;
    copy.periodId = periodId;
    copy.convertedToInvoiceId = convertedToInvoiceId;
    copy.offerValidUntil = offerValidUntil;
    copy.costCalculationBasis = costCalculationBasis;
    copy.termsAndConditions = termsAndConditions;
    copy.archived = archived;
    copy.renderedHtml = renderedHtml;
    copy.templateId = templateId;
    copy.cancelsInvoiceId = cancelsInvoiceId;
    copy.taxTreatment = taxTreatment;
    copy.taxExemptionReason = taxExemptionReason;
    copy.partySnapshot = partySnapshot;
    copy.cashDiscountPercent = cashDiscountPercent;
    copy.cashDiscountDays = cashDiscountDays;
    copy.computedTaxAmount = computedTaxAmount;
    return copy;
  }

  // Standard Getters and Setters
  public int getId() {
    return id;
  }

  public void setId(int id) {
    this.id = id;
  }

  public int getCustomerId() {
    return customerId;
  }

  public void setCustomerId(int customerId) {
    this.customerId = customerId;
  }

  public String getInvoiceDate() {
    return invoiceDate;
  }

  public void setInvoiceDate(String invoiceDate) {
    this.invoiceDate = invoiceDate != null ? invoiceDate : "";
  }

  public String getDueDate() {
    return dueDate;
  }

  public void setDueDate(String dueDate) {
    this.dueDate = dueDate != null ? dueDate : "";
  }

  public BigDecimal getTotalPrice() {
    return totalPrice;
  }

  public void setTotalPrice(BigDecimal totalPrice) {
    this.totalPrice = totalPrice;
  }

  public BigDecimal getTaxRate() {
    return taxRate;
  }

  public void setTaxRate(BigDecimal taxRate) {
    this.taxRate = taxRate;
  }

  public String getPaidDate() {
    return paidDate;
  }

  public void setPaidDate(String paidDate) {
    this.paidDate = paidDate != null ? paidDate : "";
  }

  public LocalDate getPaidDateAsLocalDate() {
    try {
      return isPaid() ? LocalDate.parse(paidDate) : null;
    } catch (Exception e) {
      return null;
    }
  }

  public boolean isPaid() {
    return paidDate != null && !paidDate.isEmpty();
  }

  public void setPaid(boolean paid) {
    this.paidDate = paid ? (isPaid() ? paidDate : LocalDate.now().toString()) : "";
  }

  public String getNotes() {
    return notes;
  }

  public void setNotes(String notes) {
    this.notes = notes != null ? notes : "";
  }

  // v2 Getters and Setters
  public String getDocumentNumber() {
    return documentNumber;
  }

  public void setDocumentNumber(String documentNumber) {
    this.documentNumber = documentNumber != null ? documentNumber : "";
  }

  public int getVersion() {
    return version;
  }

  public void setVersion(int version) {
    this.version = version;
  }

  public int getIsLatest() {
    return latest;
  }

  public void setIsLatest(int isLatest) {
    this.latest = isLatest;
  }

  public boolean isLatest() {
    return latest == 1;
  }

  public int getDocumentTypeId() {
    return documentTypeId;
  }

  public void setDocumentTypeId(int documentTypeId) {
    this.documentTypeId = documentTypeId;
  }

  public int getDocumentStatusId() {
    return documentStatusId;
  }

  public void setDocumentStatusId(int documentStatusId) {
    this.documentStatusId = documentStatusId;
  }

  public int getVersionGroupId() {
    return versionGroupId;
  }

  public void setVersionGroupId(int versionGroupId) {
    this.versionGroupId = versionGroupId;
  }

  public String getWorkStartDate() {
    return workStartDate;
  }

  public void setWorkStartDate(String workStartDate) {
    this.workStartDate = workStartDate != null ? workStartDate : "";
  }

  public String getWorkEndDate() {
    return workEndDate;
  }

  public void setWorkEndDate(String workEndDate) {
    this.workEndDate = workEndDate != null ? workEndDate : "";
  }

  /** Present on series documents and their credit notes. */
  public BillingSnapshot getBilling() {
    return billing;
  }

  public void setBilling(BillingSnapshot billing) {
    this.billing = billing;
  }

  public int getParentInvoiceId() {
    return parentInvoiceId;
  }

  public void setParentInvoiceId(int parentInvoiceId) {
    this.parentInvoiceId = parentInvoiceId;
  }

  public int getPeriodId() {
    return periodId;
  }

  public void setPeriodId(int periodId) {
    this.periodId = periodId;
  }

  public int getConvertedToInvoiceId() {
    return convertedToInvoiceId;
  }

  public void setConvertedToInvoiceId(int convertedToInvoiceId) {
    this.convertedToInvoiceId = convertedToInvoiceId;
  }

  public String getOfferValidUntil() {
    return offerValidUntil;
  }

  public void setOfferValidUntil(String offerValidUntil) {
    this.offerValidUntil = offerValidUntil != null ? offerValidUntil : "";
  }

  public String getCostCalculationBasis() {
    return costCalculationBasis;
  }

  public void setCostCalculationBasis(String costCalculationBasis) {
    this.costCalculationBasis = costCalculationBasis != null ? costCalculationBasis : "";
  }

  public String getTermsAndConditions() {
    return termsAndConditions;
  }

  public void setTermsAndConditions(String termsAndConditions) {
    this.termsAndConditions = termsAndConditions != null ? termsAndConditions : "";
  }

  public int getArchived() {
    return archived;
  }

  public void setArchived(int archived) {
    this.archived = archived;
  }

  public boolean isArchived() {
    return archived == 1;
  }

  public String getRenderedHtml() {
    return renderedHtml;
  }

  public void setRenderedHtml(String renderedHtml) {
    this.renderedHtml = renderedHtml != null ? renderedHtml : "";
  }

  public Integer getTemplateId() {
    return templateId;
  }

  public void setTemplateId(Integer templateId) {
    this.templateId = templateId;
  }

  /**
   * The invoice this document cancels. Only set on a {@code CREDIT_NOTE} (Stornorechnung).
   *
   * @return the cancelled invoice's id, or 0 if this document cancels nothing
   */
  public int getCancelsInvoiceId() {
    return cancelsInvoiceId;
  }

  public void setCancelsInvoiceId(int cancelsInvoiceId) {
    this.cancelsInvoiceId = cancelsInvoiceId;
  }

  /**
   * How VAT applies to the whole document: {@code STANDARD}, {@code SMALL_BUSINESS}, {@code
   * REVERSE_CHARGE} or {@code TAX_EXEMPT} (see {@code TaxTreatment}).
   *
   * @return the treatment name
   */
  public String getTaxTreatment() {
    return taxTreatment;
  }

  public void setTaxTreatment(String taxTreatment) {
    this.taxTreatment = taxTreatment == null || taxTreatment.isBlank() ? "STANDARD" : taxTreatment;
  }

  /**
   * The legal basis printed for a {@code TAX_EXEMPT} document, e.g. "gemäß § 4 Nr. 14 UStG".
   *
   * @return the reason, empty if none
   */
  public String getTaxExemptionReason() {
    return taxExemptionReason;
  }

  public void setTaxExemptionReason(String taxExemptionReason) {
    this.taxExemptionReason = taxExemptionReason != null ? taxExemptionReason : "";
  }

  /**
   * Seller and buyer data as JSON, frozen when the document was issued ({@code PartySnapshot}).
   * Empty for drafts and for documents issued before the snapshot existed.
   *
   * @return the JSON, or empty
   */
  public String getPartySnapshot() {
    return partySnapshot;
  }

  public void setPartySnapshot(String partySnapshot) {
    this.partySnapshot = partySnapshot != null ? partySnapshot : "";
  }

  /** Effective Skonto frozen on issue (#142), or {@code null} for none. */
  public CashDiscount getCashDiscount() {
    return CashDiscount.from(cashDiscountPercent, cashDiscountDays);
  }

  /** Stores both Skonto values together or clears both when the discount is absent. */
  public void setCashDiscount(BigDecimal percent, Integer days) {
    cashDiscountPercent = percent;
    cashDiscountDays = days;
  }

  // Calculated Properties
  public BigDecimal getNetAmount() {
    return totalPrice;
  }

  /**
   * Tax at the document's single default rate. Only an approximation for documents whose lines all
   * carry that rate; real amounts come from {@code VatCalculator}.
   *
   * @return net × default rate
   */
  public BigDecimal getTaxAmount() {
    if (computedTaxAmount != null) {
      return computedTaxAmount;
    }
    return getNetAmount().multiply(getTaxRate()).movePointLeft(2);
  }

  /**
   * Sets the exact tax (sum of the rate groups) so {@link #getTaxAmount} and {@link
   * #getGrossAmount} report it. Set by the renderer before variables such as {@code {{steuer}}} are
   * substituted; never stored.
   *
   * @param computedTaxAmount the tax from {@code VatCalculator}
   */
  public void setComputedTaxAmount(BigDecimal computedTaxAmount) {
    this.computedTaxAmount = computedTaxAmount;
  }

  public BigDecimal getGrossAmount() {
    return getNetAmount().add(getTaxAmount());
  }

  /**
   * The document number for display, PDF and file names. Drafts of invoice types have no number
   * until they are issued; they show {@value #DRAFT_LABEL} instead of an invented number, so a
   * draft PDF can never be mistaken for an issued invoice.
   *
   * @return the document number, or {@value #DRAFT_LABEL} if none has been assigned yet
   */
  public String getFormattedInvoiceNumber() {
    return documentNumber == null || documentNumber.isEmpty() ? DRAFT_LABEL : documentNumber;
  }

  @Override
  public String toString() {
    return String.format(
        "Invoice %s: %.2f€ (gross, %s)",
        getFormattedInvoiceNumber(), getGrossAmount(), isPaid() ? "bezahlt" : "offen");
  }
}
