package de.billery.document;

import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.numbering.DocumentNumberService;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Copies a document with its item tree into a new draft (out of {@link DocumentService}, #71): the
 * "Duplizieren" of the document view and the drafts of recurring invoices. A copy of an invoice
 * type gets no number until it is issued; other types reserve the next number of their series;
 * credit notes cannot be copied. The copy keeps the source's per-document template, takes the tax
 * treatment a new draft gets today (§ 19 UStG follows the company data) and starts its own version
 * group. Runs inside the caller's transaction.
 */
final class DocumentCopier {

  private final InvoiceRepository invoiceRepository;
  private final DocumentHistoryRepository historyRepository;
  private final DocumentNumberService documentNumberService;
  private final UnaryOperator<TaxTreatment> draftTreatment;
  private final Consumer<Invoice> snapshot;

  /**
   * What the copy gets instead of the source's values.
   *
   * @param invoiceDate the document date (ISO)
   * @param dueDate the due date (ISO, empty for none)
   * @param workStartDate the start of the service period (ISO, empty for none)
   * @param workEndDate its end (ISO, empty for none)
   * @param itemText applied to every line's name and description
   * @param historyNote the note of the copy's {@code CREATED} history entry
   */
  record Copy(
      String invoiceDate,
      String dueDate,
      String workStartDate,
      String workEndDate,
      UnaryOperator<String> itemText,
      String historyNote) {}

  /**
   * @param invoiceRepository reads the source, stores the copy
   * @param historyRepository logs the copy's creation
   * @param documentNumberService reserves the number of a non-invoice copy
   * @param draftTreatment the tax treatment a new draft gets for the requested one
   * @param snapshot stores the copy's HTML snapshot
   */
  DocumentCopier(
      InvoiceRepository invoiceRepository,
      DocumentHistoryRepository historyRepository,
      DocumentNumberService documentNumberService,
      UnaryOperator<TaxTreatment> draftTreatment,
      Consumer<Invoice> snapshot) {
    this.invoiceRepository = invoiceRepository;
    this.historyRepository = historyRepository;
    this.documentNumberService = documentNumberService;
    this.draftTreatment = draftTreatment;
    this.snapshot = snapshot;
  }

  /**
   * Copies the source.
   *
   * @param source the document to copy
   * @param copy the values the copy gets
   * @return the stored copy
   * @throws DocumentStateException (409) for a credit note
   */
  Invoice copy(Invoice source, Copy copy) {
    if (source.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      throw new DocumentStateException(ErrorCode.CREDIT_NOTE_NOT_CLONABLE.with());
    }
    TaxTreatment treatment = draftTreatment.apply(TaxTreatment.parse(source.getTaxTreatment()));
    BigDecimal taxRate = DocumentService.defaultRate(treatment, source.getTaxRate());
    String documentNumber =
        DocumentType.isInvoice(source.getDocumentTypeId())
            ? ""
            : documentNumberService.generateDocumentNumber(
                source.getDocumentTypeId(), java.time.LocalDate.parse(copy.invoiceDate()));

    Invoice clone =
        new Invoice(
            0,
            source.getCustomerId(),
            copy.invoiceDate(),
            copy.dueDate(),
            source.getTotalPrice(),
            taxRate,
            "",
            source.getNotes(),
            documentNumber,
            1,
            1,
            source.getDocumentTypeId(),
            1,
            0,
            copy.workStartDate(),
            copy.workEndDate(),
            0,
            0,
            0,
            source.getOfferValidUntil(),
            source.getCostCalculationBasis(),
            source.getTermsAndConditions(),
            0);
    // The per-document template override is shared, not duplicated.
    clone.setTemplateId(source.getTemplateId());
    clone.setTaxTreatment(treatment.name());
    clone.setTaxExemptionReason(source.getTaxExemptionReason());
    invoiceRepository.save(clone);
    clone.setVersionGroupId(clone.getId());
    invoiceRepository.update(clone);

    List<InvoiceItem> sourceItems = invoiceRepository.findItemsByInvoiceId(source.getId());
    for (InvoiceItem item : sourceItems) {
      copyItemTree(clone.getId(), item, 0, taxRate, copy.itemText());
    }
    snapshot.accept(clone);
    historyRepository.log(
        clone.getId(), DocumentHistoryRepository.ACTION_CREATED, copy.historyNote());
    return clone;
  }

  /**
   * Copies a line and its sub-items. A line whose rate is not allowed under STANDARD (e.g. 0 from a
   * Kleinunternehmer document) gets the copy's default rate; a note line keeps only its text.
   */
  private void copyItemTree(
      int invoiceId,
      InvoiceItem source,
      int parentId,
      BigDecimal defaultRate,
      UnaryOperator<String> itemText) {
    boolean isNote = InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(source.getItemType());
    InvoiceItem copy =
        new InvoiceItem(
            0,
            invoiceId,
            source.getItemType(),
            isNote ? 0 : source.getItemId(),
            isNote ? BigDecimal.ONE : source.getQuantity(),
            isNote ? BigDecimal.ZERO : source.getUnitPrice(),
            isNote ? BigDecimal.ZERO : source.getTotalPrice());
    copy.setParentItemId(parentId);
    copy.setItemName(itemText.apply(source.getItemName() != null ? source.getItemName() : ""));
    copy.setItemDescription(
        itemText.apply(source.getItemDescription() != null ? source.getItemDescription() : ""));
    copy.setUnit(isNote ? "" : source.getUnit());
    copy.setTaxRatePercent(
        VatCalculator.isAllowedRate(source.getTaxRatePercent())
            ? source.getTaxRatePercent()
            : defaultRate);
    invoiceRepository.saveInvoiceItem(copy);
    if (source.getChildren() != null) {
      for (InvoiceItem child : source.getChildren()) {
        copyItemTree(invoiceId, child, copy.getId(), defaultRate, itemText);
      }
    }
  }
}
