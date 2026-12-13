package de.billery.document;

import de.billery.data.Invoice;
import de.billery.numbering.DocumentNumberService;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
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
  private final InvoiceItemRepository invoiceItems;
  private final DocumentHistoryRepository historyRepository;
  private final DocumentNumberService documentNumberService;
  private final UnaryOperator<TaxTreatment> draftTreatment;
  private final Consumer<Invoice> snapshot;

  /**
   * What the copy gets instead of the source's values.
   *
   * @param invoiceDate the document date (ISO)
   * @param dueDate the copy's deadline (ISO, empty for none): its due date, or for an offer its
   *     validity ({@link DocumentDeadline})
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
   * @param invoiceItems the line items of the documents
   * @param historyRepository logs the copy's creation
   * @param documentNumberService reserves the number of a non-invoice copy
   * @param draftTreatment the tax treatment a new draft gets for the requested one
   * @param snapshot stores the copy's HTML snapshot
   */
  DocumentCopier(
      InvoiceRepository invoiceRepository,
      InvoiceItemRepository invoiceItems,
      DocumentHistoryRepository historyRepository,
      DocumentNumberService documentNumberService,
      UnaryOperator<TaxTreatment> draftTreatment,
      Consumer<Invoice> snapshot) {
    this.invoiceRepository = invoiceRepository;
    this.invoiceItems = invoiceItems;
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
   * @throws DocumentStateException (409) for a credit note or a dunning letter
   */
  Invoice copy(Invoice source, Copy copy) {
    return copy(source, copy, source.getDocumentTypeId());
  }

  /**
   * Copies the source into a document of another type (an accepted offer into an invoice draft, a
   * cost calculation into an offer): tax treatment and exemption reason go along, the per-document
   * template and the fields of the source's type do not.
   *
   * @param source the document to copy
   * @param copy the values the copy gets
   * @param targetType the copy's document type
   * @return the stored copy
   * @throws DocumentStateException (409) for a credit note or a dunning letter
   */
  Invoice copy(Invoice source, Copy copy, int targetType) {
    DerivedDocuments.requireClonable(source); // credit notes and dunning letters are never copied
    boolean sameType = targetType == source.getDocumentTypeId();
    TaxTreatment treatment = draftTreatment.apply(TaxTreatment.parse(source.getTaxTreatment()));
    BigDecimal taxRate = DocumentService.defaultRate(treatment, source.getTaxRate());
    String documentNumber =
        DocumentType.isInvoice(targetType)
            ? ""
            : documentNumberService.generateDocumentNumber(
                targetType, java.time.LocalDate.parse(copy.invoiceDate()));

    Invoice clone = new Invoice();
    clone.setCustomerId(source.getCustomerId());
    clone.setInvoiceDate(copy.invoiceDate());
    clone.setTotalPrice(source.getTotalPrice());
    clone.setTaxRate(taxRate);
    clone.setNotes(source.getNotes());
    clone.setDocumentNumber(documentNumber);
    clone.setDocumentTypeId(targetType);
    // the copy's one deadline: due date of an invoice, validity of an offer (DocumentDeadline)
    DocumentDeadline.apply(clone, copy.dueDate(), copy.dueDate());
    clone.setDocumentStatusId(DocumentStatus.DRAFT);
    clone.setWorkStartDate(copy.workStartDate());
    clone.setWorkEndDate(copy.workEndDate());
    if (sameType) {
      clone.setCostCalculationBasis(source.getCostCalculationBasis());
      clone.setTermsAndConditions(source.getTermsAndConditions());
      // The per-document template override is shared, not duplicated; it belongs to its type.
      clone.setTemplateId(source.getTemplateId());
    }
    clone.setTaxTreatment(treatment.name());
    clone.setTaxExemptionReason(source.getTaxExemptionReason());
    invoiceRepository.save(clone);
    clone.setVersionGroupId(clone.getId());
    invoiceRepository.update(clone);

    // A rate not allowed under STANDARD (e.g. 0 from a Kleinunternehmer document) becomes the
    // copy's default rate.
    invoiceItems.copyTree(
        source.getId(),
        clone.getId(),
        item -> {
          item.setItemName(copy.itemText().apply(item.getItemName()));
          item.setItemDescription(copy.itemText().apply(item.getItemDescription()));
          if (!VatCalculator.isAllowedRate(item.getTaxRatePercent())) {
            item.setTaxRatePercent(taxRate);
          }
        });
    snapshot.accept(clone);
    historyRepository.log(
        clone.getId(), DocumentHistoryRepository.ACTION_CREATED, copy.historyNote());
    return clone;
  }
}
