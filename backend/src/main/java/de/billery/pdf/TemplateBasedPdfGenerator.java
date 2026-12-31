package de.billery.pdf;

import de.billery.api.error.ErrorCode;
import de.billery.data.*;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.DocumentType;
import de.billery.repository.*;
import de.billery.storage.FileStorage;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import java.util.logging.Logger;
import org.springframework.stereotype.Component;

@Component
public class TemplateBasedPdfGenerator {

  private static final Logger LOGGER = Logger.getLogger(TemplateBasedPdfGenerator.class.getName());

  private final CustomerRepository customerRepository;
  private final OwnerRepository ownerRepository;
  private final InvoiceRepository invoiceRepository;
  private final InvoiceItemRepository invoiceItems;
  private final InvoiceTemplateRepository templateRepository;
  private final FileStorage files;
  private final XhtmlToPdf xhtmlToPdf;
  private final HeaderBlocks headers;
  private final DunningRendering dunnings;
  private final DocumentStrategyRegistry strategies = new DocumentStrategyRegistry();
  private final TemplateBlockPreparation blockPreparation =
      new TemplateBlockPreparation(strategies);

  /**
   * Creates the generator.
   *
   * @param customerRepository reads the document's customer
   * @param ownerRepository reads the company data for the letterhead
   * @param invoiceRepository reads the document and its line items
   * @param invoiceItems the line items of the documents
   * @param templateRepository resolves the block template (type default or per-document override)
   * @param files resolves the logos a template refers to (only files of the active tenant)
   * @param dunnings resolves what a dunning letter adds to the render path (#70)
   */
  public TemplateBasedPdfGenerator(
      CustomerRepository customerRepository,
      OwnerRepository ownerRepository,
      InvoiceRepository invoiceRepository,
      InvoiceItemRepository invoiceItems,
      InvoiceTemplateRepository templateRepository,
      FileStorage files,
      DunningRendering dunnings) {
    this.files = files;
    this.xhtmlToPdf = new XhtmlToPdf(files);
    this.headers = new HeaderBlocks(files, invoiceRepository, strategies);
    this.dunnings = dunnings;
    this.customerRepository = customerRepository;
    this.ownerRepository = ownerRepository;
    this.invoiceRepository = invoiceRepository;
    this.invoiceItems = invoiceItems;
    this.templateRepository = templateRepository;
  }

  /**
   * Renders the invoice to PDF with its resolved block template.
   *
   * @param invoice the document to render
   * @return the PDF bytes
   * @throws IOException if HTML generation or PDF conversion fails
   * @throws MissingConfigurationException if no owner or no usable template is configured
   */
  public byte[] generatePdfInvoice(Invoice invoice) throws IOException {
    String htmlContent = generateInvoiceHtml(invoice);
    try {
      return convertHtmlToPdf(htmlContent);
    } catch (Exception e) {
      throw new IOException("Failed to convert invoice " + invoice.getId() + " to PDF", e);
    }
  }

  /**
   * Renders the invoice to the XHTML that {@link #convertHtmlToPdf} turns into a PDF. All
   * user-entered and template text is XML-escaped, so the output is always well-formed.
   *
   * @param invoice the document to render
   * @return the XHTML document
   * @throws IOException if the template blocks cannot be rendered
   * @throws MissingConfigurationException if no owner or no usable template is configured
   */
  public String generateInvoiceHtml(Invoice storedInvoice) throws IOException {
    Customer customer =
        CreditNoteRendering.buyer(
            storedInvoice, customerRepository.findById(storedInvoice.getCustomerId()));
    Owner owner = CreditNoteRendering.seller(storedInvoice, getOwner());
    List<InvoiceItem> items = invoiceItems.findByInvoiceId(storedInvoice.getId());
    Dunning dunning = dunnings.view(storedInvoice);
    InvoiceTemplate template =
        DunningRendering.withValues(dunning, loadTemplateForInvoice(storedInvoice));
    Invoice invoice = DunningRendering.renderCopy(dunning, storedInvoice);
    if (storedInvoice.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      // A Stornorechnung stores the cancelled amounts as positive values (the document type carries
      // the sign); on paper they are shown negative. The items list is a fresh, render-local copy.
      invoice = CreditNoteRendering.negatedCopy(storedInvoice);
      CreditNoteRendering.negateItems(items);
    }
    LOGGER.fine(
        () -> "Rendering invoice " + storedInvoice.getId() + " with template " + template.getId());
    try {
      return generateHtmlFromBlocks(template, invoice, customer, owner, items);
    } catch (RuntimeException e) {
      throw new IOException("Failed to render invoice " + storedInvoice.getId(), e);
    }
  }

  /**
   * Resolves the {@code {{variables}}} of a plain text (subject and text of a mail to the customer)
   * with the same values the document's PDF shows: company, customer, number, dates and the amounts
   * from {@code VatCalculator}. Unknown placeholders are removed; nothing is escaped (the text is
   * sent as plain text).
   *
   * @param text the text with placeholders
   * @param stored the document
   * @return the resolved text
   * @throws MissingConfigurationException if no company data is configured
   */
  public String resolvePlainText(String text, Invoice stored) {
    if (text == null || !text.contains("{{")) {
      return text == null ? "" : text;
    }
    Customer customer =
        CreditNoteRendering.buyer(stored, customerRepository.findById(stored.getCustomerId()));
    List<InvoiceItem> items = invoiceItems.findByInvoiceId(stored.getId());
    VatBreakdown vat = VatCalculator.receivable(stored, items);
    Dunning dunning = dunnings.view(stored);
    Invoice doc = DunningRendering.renderCopy(dunning, stored);
    doc.setComputedTaxAmount(vat.tax());
    Owner owner = CreditNoteRendering.seller(stored, getOwner());
    DocumentIban.forMail(owner, stored, templateRepository);
    String resolved = DunningRendering.resolve(dunning, text);
    return TemplateVariables.replace(
        resolved, new TemplateVariables.VariableContext(owner, customer, doc));
  }

  /**
   * Renders an unsaved template draft to PDF through the same pipeline as real documents, for the
   * template editor's "exact preview". Nothing is stored.
   *
   * @param draft the editor's template (blocks, CSS, margins)
   * @param invoiceId the document to render with, or {@code null} for a built-in sample document
   * @return the PDF bytes
   * @throws IOException if HTML generation or PDF conversion fails
   * @throws MissingConfigurationException if the draft has no blocks or no owner is configured
   * @throws DocumentNotFoundException if {@code invoiceId} does not exist
   */
  public byte[] generateTemplatePreviewPdf(InvoiceTemplate draft, Integer invoiceId)
      throws IOException {
    String html = generateTemplatePreviewHtml(draft, invoiceId);
    try {
      return convertHtmlToPdf(html);
    } catch (Exception e) {
      throw new IOException("Failed to convert the template preview to PDF", e);
    }
  }

  /**
   * XHTML of {@link #generateTemplatePreviewPdf}.
   *
   * @param draft the editor's template
   * @param invoiceId the document to render with, or {@code null} for the sample document
   * @return the XHTML document
   */
  public String generateTemplatePreviewHtml(InvoiceTemplate draft, Integer invoiceId) {
    if (!draft.hasValidBlocks()) {
      throw new MissingConfigurationException(ErrorCode.TEMPLATE_NO_BLOCKS.with());
    }
    InvoiceTemplate template = draft;
    Invoice invoice;
    Customer customer;
    List<InvoiceItem> items;
    if (invoiceId != null) {
      Invoice stored = invoiceRepository.findById(invoiceId);
      if (stored == null) {
        throw new DocumentNotFoundException(invoiceId);
      }
      customer =
          CreditNoteRendering.buyer(stored, customerRepository.findById(stored.getCustomerId()));
      items = invoiceItems.findByInvoiceId(invoiceId);
      Dunning dunning = dunnings.view(stored);
      template = DunningRendering.withValues(dunning, draft);
      invoice = DunningRendering.renderCopy(dunning, stored);
      if (stored.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
        invoice = CreditNoteRendering.negatedCopy(stored);
        CreditNoteRendering.negateItems(items);
      }
    } else {
      items = PreviewSamples.items();
      invoice = PreviewSamples.invoice(draft.getDocumentTypeId(), items);
      customer = PreviewSamples.customer();
      if (draft.getDocumentTypeId() == DocumentType.DUNNING) {
        template = DunningRendering.withSampleValues(draft);
      }
    }
    return generateHtmlFromBlocks(
        template,
        invoice,
        customer,
        CreditNoteRendering.seller(invoice, getOwner()),
        items,
        invoiceId == null);
  }

  /**
   * Resolves the template to render an invoice with. Honours the per-document override stored on
   * {@code invoice.templateId}; falls back to the document-type default picker when the override is
   * absent, missing, or has no usable block JSON.
   */
  InvoiceTemplate loadTemplateForInvoice(Invoice invoice) {
    if (invoice.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      // A Stornorechnung looks like the invoice it cancels: same override or type default.
      Invoice cancelled = invoiceRepository.findById(invoice.getCancelsInvoiceId());
      if (cancelled != null) {
        return loadTemplateForInvoice(cancelled);
      }
    }
    InvoiceTemplate selected = templateRepository.findForDocument(invoice);
    if (selected == null) {
      throw new MissingConfigurationException(
          ErrorCode.TEMPLATE_MISSING_FOR_TYPE.with("type", invoice.getDocumentTypeId()));
    }
    return selected;
  }

  /**
   * Renders a template with the given document data to XHTML. Package-private for the renderer
   * parity test.
   *
   * @param template the block template
   * @param invoice the document (credit notes already negated)
   * @param customer the buyer
   * @param owner the seller
   * @param items the line-item tree
   * @return the XHTML document
   */
  String generateHtmlFromBlocks(
      InvoiceTemplate template,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items) {
    return generateHtmlFromBlocks(template, invoice, customer, owner, items, false);
  }

  /** Sample previews never offer an actual transfer. */
  private String generateHtmlFromBlocks(
      InvoiceTemplate template,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items,
      boolean sample) {
    List<Map<String, Object>> blocks = blockPreparation.prepare(template, invoice);
    DocumentIban.forPage(owner, invoice, blocks);
    return renderPage(template, blocks, invoice, customer, owner, items, sample);
  }

  /**
   * Renders a template for its DOCX / ODT export: every field is printed as entered, because the
   * import reads it back. The payment block keeps its own IBAN field.
   *
   * @param template the template with marked fields
   * @param invoice the sample document
   * @param customer the sample buyer
   * @param owner the company, may be {@code null}
   * @param items the sample line items
   * @return the XHTML document
   */
  String generateExportHtml(
      InvoiceTemplate template,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items) {
    List<Map<String, Object>> blocks = blockPreparation.prepare(template, invoice);
    return renderPage(template, blocks, invoice, customer, owner, items, true);
  }

  private String renderPage(
      InvoiceTemplate template,
      List<Map<String, Object>> blocks,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items,
      boolean sample) {

    // One VAT computation per render; the items are already negated for a credit note.
    VatBreakdown vat = VatCalculator.receivable(invoice, items);
    invoice.setComputedTaxAmount(vat.tax());

    List<String> rendered = new ArrayList<>();
    List<Boolean> halfWidth = new ArrayList<>();
    for (Map<String, Object> block : blocks) {
      String blockType = (String) block.get("type");
      Map<String, Object> blockData = (Map<String, Object>) block.get("data");
      Map<String, Object> blockConfig = (Map<String, Object>) block.get("config");

      rendered.add(
          renderBlock(
              blockType, blockData, blockConfig, invoice, customer, owner, items, vat, sample));
      halfWidth.add("half".equals(BlockConfig.text(blockConfig, "width", "full")));
    }
    BillingRendering.insertStatement(invoice, blocks, rendered, halfWidth);
    return DocumentPage.wrap(template, invoice, layoutBlocks(rendered, halfWidth));
  }

  /** Live preview uses the effective stored template for the optional bank identifier. */
  public Map<String, String> giroCode(Invoice stored) {
    if (!DocumentType.isInvoice(stored.getDocumentTypeId())
        && stored.getDocumentTypeId() != DocumentType.DUNNING) {
      return Collections.singletonMap("image", null);
    }
    Invoice invoice = DunningRendering.renderCopy(dunnings.view(stored), stored);
    List<Map<String, Object>> blocks =
        blockPreparation.prepare(loadTemplateForInvoice(stored), invoice);
    Owner owner = CreditNoteRendering.seller(invoice, getOwner());
    DocumentIban.forPage(owner, invoice, blocks);
    VatBreakdown vat =
        VatCalculator.receivable(invoice, invoiceItems.findByInvoiceId(invoice.getId()));
    String image = transfer(invoice, owner, vat, GiroCode.bankIdentifier(blocks));
    return image == null
        ? Collections.singletonMap("image", null)
        : Map.of("image", image, "iban", GiroCode.account(owner));
  }

  /** Recompute the principal once, including reversals. Fees alone never trigger a transfer. */
  private String transfer(Invoice invoice, Owner owner, VatBreakdown vat, String bic) {
    Dunning letter = dunnings.view(invoice);
    Invoice source = letter == null ? invoice : invoiceRepository.findById(letter.invoiceId());
    if (source == null
        || source.getDocumentStatusId() == de.billery.document.DocumentStatus.CANCELLED) {
      return null;
    }
    BigDecimal amount =
        letter == null
            ? vat.gross()
            : VatCalculator.receivable(source, invoiceItems.findByInvoiceId(source.getId()))
                .gross();
    if (source.getId() > 0 && DocumentType.isInvoice(source.getDocumentTypeId())) {
      amount = amount.subtract(invoiceRepository.paidAmount(source.getId()));
    }
    if (letter != null && amount.signum() > 0) {
      amount = amount.add(letter.previousFees()).add(letter.fee());
    }
    return GiroCode.image(owner, invoice, amount, bic);
  }

  private String renderBlock(
      String blockType,
      Map<String, Object> blockData,
      Map<String, Object> blockConfig,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items,
      VatBreakdown vat,
      boolean sample) {

    Map<String, Object> localBlockData = blockData != null ? blockData : new HashMap<>();
    Map<String, Object> localBlockConfig = blockConfig != null ? blockConfig : new HashMap<>();

    // Every variable resolves in every block: users should not need to know which block has
    // which data.
    TemplateVariables.VariableContext vars =
        new TemplateVariables.VariableContext(owner, customer, invoice);

    return switch (blockType) {
      case "header" -> headers.renderHeader(localBlockData, localBlockConfig, vars);
      case "address" -> headers.renderAddress(localBlockData, localBlockConfig, vars);
      case "invoice-meta" -> headers.renderInvoiceMeta(localBlockData, localBlockConfig, vars);
      case "line-items" ->
          ItemBlocks.renderLineItems(
              localBlockData, localBlockConfig, items, vat.groups().size() > 1);
      case "totals" -> ItemBlocks.renderTotals(localBlockData, localBlockConfig, invoice, vat);
      case "notes" -> TextBlocks.renderNotesBlock(localBlockData, localBlockConfig, vars);
      case "payment" ->
          TextBlocks.renderPayment(
              localBlockData,
              localBlockConfig,
              vars,
              !sample && BlockConfig.flag(localBlockConfig, "showGiroCode", false)
                  ? transfer(invoice, owner, vat, BlockConfig.text(localBlockData, "bic", ""))
                  : null);
      case "footer" -> TextBlocks.renderFooter(localBlockData, localBlockConfig, vars);
      default -> "";
    };
  }

  /** Groups consecutive half-width blocks in the same rows as the editor preview. */
  static String layoutBlocks(List<String> rendered, List<Boolean> halfWidth) {
    return DocumentPage.layoutBlocks(rendered, halfWidth);
  }

  /**
   * Turns the XHTML of a document into a PDF/A-3b ({@link XhtmlToPdf}).
   *
   * @param html the XHTML, e.g. a stored snapshot
   * @return the PDF
   * @throws Exception if the XHTML cannot be parsed or laid out
   */
  public byte[] convertHtmlToPdf(String html) throws Exception {
    return xhtmlToPdf.convert(html);
  }

  /**
   * Returns the configured company (owner). There is deliberately no fallback: rendering a document
   * with placeholder company or bank data would produce a wrong invoice.
   */
  private Owner getOwner() {
    List<Owner> owners = ownerRepository.findAll();
    if (owners.isEmpty()) {
      throw new MissingConfigurationException(ErrorCode.OWNER_MISSING.with());
    }
    return owners.get(0);
  }
}
