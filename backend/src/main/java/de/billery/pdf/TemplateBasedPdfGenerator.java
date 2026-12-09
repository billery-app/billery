package de.billery.pdf;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.api.error.ErrorCode;
import de.billery.data.*;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.DocumentType;
import de.billery.repository.*;
import de.billery.repository.InvoiceItemRepository;
import de.billery.storage.FileStorage;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import java.util.logging.Level;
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
  private final ObjectMapper objectMapper = new ObjectMapper();
  private final DocumentStrategyRegistry strategies = new DocumentStrategyRegistry();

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
    Customer customer = customerRepository.findById(storedInvoice.getCustomerId());
    Owner owner = getOwner();
    List<InvoiceItem> items = invoiceItems.findByInvoiceId(storedInvoice.getId());
    Dunning dunning = dunnings.view(storedInvoice);
    InvoiceTemplate template =
        DunningRendering.withValues(dunning, loadTemplateForInvoice(storedInvoice));
    Invoice invoice = DunningRendering.renderCopy(dunning, storedInvoice);
    if (storedInvoice.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      // A Stornorechnung stores the cancelled amounts as positive values (the document type carries
      // the sign); on paper they are shown negative. The items list is a fresh, render-local copy.
      invoice = negatedCopy(storedInvoice);
      negateItems(items);
    }
    LOGGER.fine(
        () ->
            "Rendering invoice "
                + storedInvoice.getId()
                + " with template "
                + template.getId()
                + (Integer.valueOf(template.getId()).equals(storedInvoice.getTemplateId())
                    ? " (override)"
                    : ""));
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
    Customer customer = customerRepository.findById(stored.getCustomerId());
    List<InvoiceItem> items = invoiceItems.findByInvoiceId(stored.getId());
    VatBreakdown vat = VatCalculator.calculate(items, TaxTreatment.parse(stored.getTaxTreatment()));
    Dunning dunning = dunnings.view(stored);
    Invoice doc = DunningRendering.renderCopy(dunning, stored);
    doc.setComputedTaxAmount(vat.tax());
    String resolved = DunningRendering.resolve(dunning, text);
    return TemplateVariables.replace(
        resolved, new TemplateVariables.VariableContext(getOwner(), customer, doc));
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
    if (!hasValidBlocks(draft)) {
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
      customer = customerRepository.findById(stored.getCustomerId());
      items = invoiceItems.findByInvoiceId(invoiceId);
      Dunning dunning = dunnings.view(stored);
      template = DunningRendering.withValues(dunning, draft);
      invoice = DunningRendering.renderCopy(dunning, stored);
      if (stored.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
        invoice = negatedCopy(stored);
        negateItems(items);
      }
    } else {
      items = PreviewSamples.items();
      invoice = PreviewSamples.invoice(draft.getDocumentTypeId(), items);
      customer = PreviewSamples.customer();
      if (draft.getDocumentTypeId() == DocumentType.DUNNING) {
        template = DunningRendering.withSampleValues(draft);
      }
    }
    return generateHtmlFromBlocks(template, invoice, customer, getOwner(), items);
  }

  /**
   * Returns a copy of a credit note whose net amount is negated, so net, tax and gross render (and
   * substitute into variables) as negative values. Never persisted. It keeps the tax treatment: a
   * credit note of a reverse-charge or small-business invoice charges no VAT either.
   */
  private static Invoice negatedCopy(Invoice source) {
    Invoice copy = source.copy();
    copy.setTotalPrice(source.getTotalPrice().negate());
    return copy;
  }

  /** Negates unit and line prices of a render-local item tree; quantities stay positive. */
  private static void negateItems(List<InvoiceItem> items) {
    if (items == null) {
      return;
    }
    for (InvoiceItem item : items) {
      BigDecimal total = item.getTotalPrice();
      item.setUnitPrice(item.getUnitPrice().negate());
      item.setTotalPrice(total.negate()); // BigDecimal has no negative zero
      negateItems(item.getChildren());
    }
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
    Integer templateId = invoice.getTemplateId();
    if (templateId != null) {
      InvoiceTemplate override = templateRepository.findById(templateId);
      if (override != null && hasValidBlocks(override)) {
        return override;
      }
      if (LOGGER.isLoggable(Level.WARNING)) {
        LOGGER.warning(
            "Invoice "
                + invoice.getId()
                + " references template "
                + templateId
                + " which is missing or has no blocks; falling back to type default");
      }
    }
    return getTemplateForDocumentType(invoice.getDocumentTypeId());
  }

  private InvoiceTemplate getTemplateForDocumentType(Integer documentTypeId) {
    List<InvoiceTemplate> templates = templateRepository.findByDocumentTypeId(documentTypeId);

    for (InvoiceTemplate template : templates) {
      if (template.isDefault() && hasValidBlocks(template)) {
        return template;
      }
    }

    for (InvoiceTemplate template : templates) {
      if (hasValidBlocks(template)) {
        return template;
      }
    }

    if (!templates.isEmpty() && hasValidBlocks(templates.get(0))) {
      return templates.get(0);
    }

    throw new MissingConfigurationException(
        ErrorCode.TEMPLATE_MISSING_FOR_TYPE.with("type", documentTypeId));
  }

  private boolean hasValidBlocks(InvoiceTemplate template) {
    return template.getBlocks() != null
        && !template.getBlocks().isEmpty()
        && !"[]".equals(template.getBlocks())
        && !"null".equals(template.getBlocks());
  }

  /**
   * Renders a template with the given document data to XHTML (no database access except the
   * cancelled invoice of a credit note). Package-private for the renderer parity test.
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

    String cssContent = template.getCssContent() != null ? template.getCssContent() : "";
    String blocksJson = template.getBlocks() != null ? template.getBlocks() : "[]";

    LOGGER.fine("PDF Generator: Parsing blocks, JSON length: " + blocksJson.length());
    List<Map<String, Object>> blocks = parseBlocks(blocksJson);
    LOGGER.fine("PDF Generator: Parsed " + blocks.size() + " blocks");
    blocks.sort(Comparator.comparingInt(b -> ((Number) b.getOrDefault("order", 0)).intValue()));
    migrateInvoiceTitle(blocks);
    if (invoice.getDocumentTypeId() == DocumentType.CREDIT_NOTE) {
      overrideInvoiceTitle(
          blocks, strategies.getStrategy(DocumentType.CREDIT_NOTE).getDisplayName());
    }

    // One VAT computation per render; the items are already negated for a credit note.
    VatBreakdown vat =
        VatCalculator.calculate(items, TaxTreatment.parse(invoice.getTaxTreatment()));
    invoice.setComputedTaxAmount(vat.tax());

    List<String> rendered = new ArrayList<>();
    List<Boolean> halfWidth = new ArrayList<>();
    for (Map<String, Object> block : blocks) {
      String blockType = (String) block.get("type");
      Map<String, Object> blockData = (Map<String, Object>) block.get("data");
      Map<String, Object> blockConfig = (Map<String, Object>) block.get("config");

      rendered.add(
          renderBlock(blockType, blockData, blockConfig, invoice, customer, owner, items, vat));
      halfWidth.add("half".equals(BlockConfig.text(blockConfig, "width", "full")));
    }
    String bodyContent = layoutBlocks(rendered, halfWidth);

    StringBuilder html = new StringBuilder();
    html.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    html.append(
        "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">\n");
    html.append("<html xmlns=\"http://www.w3.org/1999/xhtml\">\n");
    html.append("<head>\n");
    html.append("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\"/>\n");
    html.append("<title>")
        .append(TemplateVariables.escapeHtml(invoice.getFormattedInvoiceNumber()))
        .append("</title>\n");

    html.append("<style type=\"text/css\">\n");
    html.append(DocumentCss.BASE);
    html.append(DocumentCss.forStyleElement(cssContent));
    html.append("</style>\n");

    html.append("</head>\n<body>\n");
    html.append("<div class=\"invoice-box\" style=\"padding: ")
        .append(template.getMarginTopMm())
        .append("mm ")
        .append(template.getMarginRightMm())
        .append("mm ")
        .append(template.getMarginBottomMm())
        .append("mm ")
        .append(template.getMarginLeftMm())
        .append("mm;\">\n");
    html.append(bodyContent);
    html.append("</div>\n");
    html.append("</body>\n</html>");

    String htmlString = html.toString();
    htmlString = XhtmlToPdf.fixSelfClosingTags(htmlString);
    LOGGER.fine("PDF Generator: Generated HTML, length: " + htmlString.length());

    return htmlString;
  }

  /**
   * Replaces the title of the invoice-meta block. A credit note borrows the cancelled invoice's
   * template, whose title says "Rechnung"; it must say "Stornorechnung".
   */
  private static void overrideInvoiceTitle(List<Map<String, Object>> blocks, String title) {
    for (Map<String, Object> block : blocks) {
      if ("invoice-meta".equals(block.get("type")) && block.get("data") instanceof Map<?, ?>) {
        ((Map<String, Object>) block.get("data")).put("invoiceTitle", title);
      }
    }
  }

  private void migrateInvoiceTitle(List<Map<String, Object>> blocks) {
    Map<String, Object> header = null;
    Map<String, Object> meta = null;
    for (Map<String, Object> block : blocks) {
      String type = (String) block.get("type");
      if ("header".equals(type)) {
        header = block;
      } else if ("invoice-meta".equals(type)) {
        meta = block;
      }
    }
    if (header != null && meta != null) {
      Map<String, Object> headerData = (Map<String, Object>) header.get("data");
      Map<String, Object> metaData = (Map<String, Object>) meta.get("data");
      if (headerData != null && metaData != null) {
        if (headerData.containsKey("invoiceTitle") && !metaData.containsKey("invoiceTitle")) {
          metaData.put("invoiceTitle", headerData.get("invoiceTitle"));
          headerData.remove("invoiceTitle");
        }
      }
      Map<String, Object> headerConfig = (Map<String, Object>) header.get("config");
      if (headerConfig != null) {
        headerConfig.remove("layout");
      }
    }
  }

  private List<Map<String, Object>> parseBlocks(String blocksJson) {
    if (blocksJson == null || blocksJson.isEmpty()) {
      return new ArrayList<>();
    }

    try {
      return objectMapper.readValue(blocksJson, new TypeReference<>() {});
    } catch (Exception e) {
      LOGGER.warning("Error parsing blocks JSON: " + e.getMessage());
      return new ArrayList<>();
    }
  }

  private String renderBlock(
      String blockType,
      Map<String, Object> blockData,
      Map<String, Object> blockConfig,
      Invoice invoice,
      Customer customer,
      Owner owner,
      List<InvoiceItem> items,
      VatBreakdown vat) {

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
      case "payment" -> TextBlocks.renderPayment(localBlockData, localBlockConfig, vars);
      case "footer" -> TextBlocks.renderFooter(localBlockData, localBlockConfig, vars);
      default -> "";
    };
  }

  /**
   * Arranges rendered blocks on the page. Blocks are full width by default; two consecutive blocks
   * with {@code config.width = "half"} share one row (e.g. recipient left, document data right), a
   * half-width block without a partner takes the left half. Rows are tables because Flying Saucer
   * has no flexbox. The editor preview groups blocks the same way ({@code blockModel.ts >
   * layoutRows}).
   *
   * @param rendered HTML of each block, in order
   * @param halfWidth whether each block is half width
   * @return the page body HTML
   */
  static String layoutBlocks(List<String> rendered, List<Boolean> halfWidth) {
    StringBuilder body = new StringBuilder();
    int i = 0;
    while (i < rendered.size()) {
      if (!halfWidth.get(i)) {
        body.append(rendered.get(i));
        i++;
        continue;
      }
      boolean paired = i + 1 < rendered.size() && halfWidth.get(i + 1);
      body.append(
              "<table class=\"block-row\" style=\"width: 100%; border-collapse: collapse; margin: 0;\">")
          .append(
              "<tr><td style=\"width: 50%; vertical-align: top; padding: 0 12px 0 0; border: none;\">")
          .append(rendered.get(i))
          .append(
              "</td><td style=\"width: 50%; vertical-align: top; padding: 0 0 0 12px; border: none;\">")
          .append(paired ? rendered.get(i + 1) : "")
          .append("</td></tr></table>");
      i += paired ? 2 : 1;
    }
    return body.toString();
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
