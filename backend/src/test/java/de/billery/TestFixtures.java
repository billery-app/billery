package de.billery;

import de.billery.api.dto.DocumentUpdate;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.data.Customer;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Owner;
import de.billery.tax.VatBreakdown;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Test data with sensible defaults (#84): a test names only what it is about. {@link
 * #invoiceDto(Integer)} is a new document as the SPA sends it, {@link #invoiceDto(InvoiceDto)} a
 * stored one sent back with changes, {@link #line(String, BigDecimal, BigDecimal)} one priced line,
 * {@link #owner()} and {@link #customer()} complete master data (an e-invoice can be made from
 * them). The builders replace the 25 and 13 positional arguments of {@code InvoiceDto} and {@code
 * InvoiceItemDto}: a new DTO field then needs a default here, not an edit in every test.
 */
public final class TestFixtures {

  private TestFixtures() {}

  /**
   * A new document of today for a customer, as the document form sends it: due in 14 days, service
   * date today, 19 % default rate, an invoice (type 1) without lines and not archived.
   *
   * @param customerId the customer
   * @return a builder to change what the test is about
   */
  public static InvoiceDtoBuilder invoiceDto(Integer customerId) {
    LocalDate today = LocalDate.now();
    return new InvoiceDtoBuilder()
        .customerId(customerId)
        .invoiceDate(today)
        .dueDate(today.plusDays(14))
        .workStartDate(today)
        .taxRate(BigDecimal.valueOf(19))
        .documentTypeId(1)
        .items(List.of())
        .archived(false);
  }

  /**
   * A document with every field empty, for a request that sends only some of them.
   *
   * @return a builder holding nothing
   */
  public static InvoiceDtoBuilder blankInvoiceDto() {
    return new InvoiceDtoBuilder();
  }

  /**
   * The body of a {@code PUT} that leaves out the fields {@code sent} does not set.
   *
   * @param sent the fields to send
   * @return the update, without any explicit {@code null}
   */
  public static DocumentUpdate update(InvoiceDto sent) {
    return new DocumentUpdate(sent, Set.of());
  }

  /**
   * A stored document as the API returned it, to send it back with changes ({@code PUT}).
   *
   * @param stored the document as read
   * @return a builder holding every field of it
   */
  public static InvoiceDtoBuilder invoiceDto(InvoiceDto stored) {
    return new InvoiceDtoBuilder()
        .id(stored.id())
        .customerId(stored.customerId())
        .customerName(stored.customerName())
        .invoiceNumber(stored.invoiceNumber())
        .documentStatusId(stored.documentStatusId())
        .invoiceDate(stored.invoiceDate())
        .dueDate(stored.dueDate())
        .netAmount(stored.netAmount())
        .taxRate(stored.taxRate())
        .taxAmount(stored.taxAmount())
        .grossAmount(stored.grossAmount())
        .paidDate(stored.paidDate())
        .notes(stored.notes())
        .documentTypeId(stored.documentTypeId())
        .items(stored.items())
        .archived(stored.archived())
        .workStartDate(stored.workStartDate())
        .workEndDate(stored.workEndDate())
        .templateId(stored.templateId())
        .paidAmount(stored.paidAmount())
        .cancelsInvoiceId(stored.cancelsInvoiceId())
        .cancelledByInvoiceId(stored.cancelledByInvoiceId())
        .taxTreatment(stored.taxTreatment())
        .taxExemptionReason(stored.taxExemptionReason())
        .vatGroups(stored.vatGroups());
  }

  /**
   * One priced line as the document form sends it: a free article line (no catalog entry), unit
   * "Stk", no sub-lines, the document's default rate.
   *
   * @param name the line's name
   * @param quantity the quantity
   * @param unitPrice the unit price
   * @return a builder to change what the test is about
   */
  public static InvoiceItemDtoBuilder line(String name, BigDecimal quantity, BigDecimal unitPrice) {
    return new InvoiceItemDtoBuilder()
        .itemType("article")
        .itemId(0)
        .itemName(name)
        .unit("Stk")
        .quantity(quantity)
        .unitPrice(unitPrice)
        .children(List.of());
  }

  /**
   * Complete company data: name, address, contact (phone and e-mail: an XRechnung needs both), tax
   * id and IBAN, no Kleinunternehmer.
   *
   * @return a new owner (id 0, not stored)
   */
  public static Owner owner() {
    return owner(false);
  }

  /**
   * Like {@link #owner()}, as a Kleinunternehmer or not.
   *
   * @param smallBusiness whether VAT is waived (§ 19 UStG)
   * @return a new owner (id 0, not stored)
   */
  public static Owner owner(boolean smallBusiness) {
    return new Owner(
        0,
        "Erika",
        "Muster",
        "Muster & Söhne GmbH",
        "GmbH",
        "12345",
        "Ort",
        "Weg",
        1,
        "030 123456",
        "info@example.de",
        "https://example.de",
        "DE123456789",
        "DE02120300000000202051",
        smallBusiness);
  }

  /** Template blocks with the totals only: enough for a PDF and an e-invoice. */
  public static final String TOTALS_BLOCKS =
      "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]";

  /**
   * Stores a default template for each document type (1 to 4: invoice, offer, credit note, order
   * confirmation), as a fresh company has.
   *
   * @param blocks the blocks of every template
   */
  public static void saveDefaultTemplates(String blocks) {
    for (int type = 1; type <= 4; type++) {
      saveDefaultTemplate(type, "Default " + type, blocks);
    }
  }

  /**
   * Stores the default template of one document type.
   *
   * @param documentTypeId the document type
   * @param name the template's name
   * @param blocks its blocks
   * @return the stored template
   */
  public static InvoiceTemplate saveDefaultTemplate(
      int documentTypeId, String name, String blocks) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName(name);
    template.setDocumentTypeId(documentTypeId);
    template.setDefault(true);
    template.setBlocks(blocks);
    return TestWiring.templateRepository().save(template);
  }

  /**
   * New number prefixes as the SPA sends them (#82): one change per type, everything else kept.
   *
   * @param prefixes the new prefix per document type
   * @return the changes for {@code NumberSchemeService.update}
   */
  public static java.util.List<de.billery.numbering.NumberSchemeService.SchemeChange> prefixChanges(
      java.util.Map<Integer, String> prefixes) {
    return prefixes.entrySet().stream()
        .map(
            e ->
                new de.billery.numbering.NumberSchemeService.SchemeChange(
                    e.getKey(), e.getValue(), null, null, null))
        .toList();
  }

  /**
   * A customer with name and address ("Test Customer", Musterstraße 1, 12345 Musterstadt), no
   * contact data.
   *
   * @return a new customer (id 0, not stored)
   */
  public static Customer customer() {
    return new Customer(
        "Test", "Customer", "12345", "Musterstadt", "Musterstraße", 1, "", "", "", "");
  }

  /** Builds an {@link InvoiceDto}; every field starts as {@code null}. */
  public static final class InvoiceDtoBuilder {
    private Integer id;
    private Integer customerId;
    private String customerName;
    private String invoiceNumber;
    private Integer documentStatusId;
    private LocalDate invoiceDate;
    private LocalDate dueDate;
    private LocalDate offerValidUntil;
    private BigDecimal netAmount;
    private BigDecimal taxRate;
    private BigDecimal taxAmount;
    private BigDecimal grossAmount;
    private LocalDate paidDate;
    private String notes;
    private Integer documentTypeId;
    private List<InvoiceItemDto> items;
    private Boolean archived;
    private LocalDate workStartDate;
    private LocalDate workEndDate;
    private Integer templateId;
    private BigDecimal paidAmount;
    private Integer cancelsInvoiceId;
    private Integer cancelledByInvoiceId;
    private String taxTreatment;
    private String taxExemptionReason;
    private List<VatBreakdown.Group> vatGroups;

    private InvoiceDtoBuilder() {}

    /**
     * @param value the id
     * @return this builder
     */
    public InvoiceDtoBuilder id(Integer value) {
      this.id = value;
      return this;
    }

    /**
     * @param value the customerId
     * @return this builder
     */
    public InvoiceDtoBuilder customerId(Integer value) {
      this.customerId = value;
      return this;
    }

    /**
     * @param value the customerName
     * @return this builder
     */
    public InvoiceDtoBuilder customerName(String value) {
      this.customerName = value;
      return this;
    }

    /**
     * @param value the invoiceNumber
     * @return this builder
     */
    public InvoiceDtoBuilder invoiceNumber(String value) {
      this.invoiceNumber = value;
      return this;
    }

    /**
     * @param value the documentStatusId
     * @return this builder
     */
    public InvoiceDtoBuilder documentStatusId(Integer value) {
      this.documentStatusId = value;
      return this;
    }

    /**
     * @param value the invoiceDate
     * @return this builder
     */
    public InvoiceDtoBuilder invoiceDate(LocalDate value) {
      this.invoiceDate = value;
      return this;
    }

    /**
     * @param value the offer's validity
     * @return this builder
     */
    public InvoiceDtoBuilder offerValidUntil(LocalDate value) {
      this.offerValidUntil = value;
      return this;
    }

    /**
     * @param value the dueDate
     * @return this builder
     */
    public InvoiceDtoBuilder dueDate(LocalDate value) {
      this.dueDate = value;
      return this;
    }

    /**
     * @param value the netAmount
     * @return this builder
     */
    public InvoiceDtoBuilder netAmount(BigDecimal value) {
      this.netAmount = value;
      return this;
    }

    /**
     * @param value the taxRate
     * @return this builder
     */
    public InvoiceDtoBuilder taxRate(BigDecimal value) {
      this.taxRate = value;
      return this;
    }

    /**
     * @param value the taxAmount
     * @return this builder
     */
    public InvoiceDtoBuilder taxAmount(BigDecimal value) {
      this.taxAmount = value;
      return this;
    }

    /**
     * @param value the grossAmount
     * @return this builder
     */
    public InvoiceDtoBuilder grossAmount(BigDecimal value) {
      this.grossAmount = value;
      return this;
    }

    /**
     * @param value the paidDate
     * @return this builder
     */
    public InvoiceDtoBuilder paidDate(LocalDate value) {
      this.paidDate = value;
      return this;
    }

    /**
     * @param value the notes
     * @return this builder
     */
    public InvoiceDtoBuilder notes(String value) {
      this.notes = value;
      return this;
    }

    /**
     * @param value the documentTypeId
     * @return this builder
     */
    public InvoiceDtoBuilder documentTypeId(Integer value) {
      this.documentTypeId = value;
      return this;
    }

    /**
     * @param value the items
     * @return this builder
     */
    public InvoiceDtoBuilder items(List<InvoiceItemDto> value) {
      this.items = value;
      return this;
    }

    /**
     * @param value the archived
     * @return this builder
     */
    public InvoiceDtoBuilder archived(Boolean value) {
      this.archived = value;
      return this;
    }

    /**
     * @param value the workStartDate
     * @return this builder
     */
    public InvoiceDtoBuilder workStartDate(LocalDate value) {
      this.workStartDate = value;
      return this;
    }

    /**
     * @param value the workEndDate
     * @return this builder
     */
    public InvoiceDtoBuilder workEndDate(LocalDate value) {
      this.workEndDate = value;
      return this;
    }

    /**
     * @param value the templateId
     * @return this builder
     */
    public InvoiceDtoBuilder templateId(Integer value) {
      this.templateId = value;
      return this;
    }

    /**
     * @param value the paidAmount
     * @return this builder
     */
    public InvoiceDtoBuilder paidAmount(BigDecimal value) {
      this.paidAmount = value;
      return this;
    }

    /**
     * @param value the cancelsInvoiceId
     * @return this builder
     */
    public InvoiceDtoBuilder cancelsInvoiceId(Integer value) {
      this.cancelsInvoiceId = value;
      return this;
    }

    /**
     * @param value the cancelledByInvoiceId
     * @return this builder
     */
    public InvoiceDtoBuilder cancelledByInvoiceId(Integer value) {
      this.cancelledByInvoiceId = value;
      return this;
    }

    /**
     * @param value the taxTreatment
     * @return this builder
     */
    public InvoiceDtoBuilder taxTreatment(String value) {
      this.taxTreatment = value;
      return this;
    }

    /**
     * @param value the taxExemptionReason
     * @return this builder
     */
    public InvoiceDtoBuilder taxExemptionReason(String value) {
      this.taxExemptionReason = value;
      return this;
    }

    /**
     * @param value the vatGroups
     * @return this builder
     */
    public InvoiceDtoBuilder vatGroups(List<VatBreakdown.Group> value) {
      this.vatGroups = value;
      return this;
    }

    /**
     * @return the InvoiceDto
     */
    public InvoiceDto build() {
      return new InvoiceDto(
          id,
          customerId,
          customerName,
          invoiceNumber,
          documentStatusId,
          invoiceDate,
          dueDate,
          netAmount,
          taxRate,
          taxAmount,
          grossAmount,
          paidDate,
          notes,
          documentTypeId,
          items,
          archived,
          workStartDate,
          workEndDate,
          templateId,
          paidAmount,
          cancelsInvoiceId,
          cancelledByInvoiceId,
          taxTreatment,
          taxExemptionReason,
          vatGroups,
          null,
          offerValidUntil,
          null,
          null);
    }
  }

  /** Builds an {@link InvoiceItemDto}; every field starts as {@code null}. */
  public static final class InvoiceItemDtoBuilder {
    private Integer unbilledItemId;
    private Integer id;
    private Integer invoiceId;
    private String itemType;
    private Integer itemId;
    private String itemName;
    private String itemDescription;
    private String unit;
    private BigDecimal quantity;
    private BigDecimal unitPrice;
    private BigDecimal totalPrice;
    private Integer parentItemId;
    private List<InvoiceItemDto> children;
    private BigDecimal taxRate;

    private InvoiceItemDtoBuilder() {}

    /**
     * @param value the id
     * @return this builder
     */
    public InvoiceItemDtoBuilder id(Integer value) {
      this.id = value;
      return this;
    }

    /**
     * @param value the invoiceId
     * @return this builder
     */
    public InvoiceItemDtoBuilder invoiceId(Integer value) {
      this.invoiceId = value;
      return this;
    }

    /**
     * @param value the itemType
     * @return this builder
     */
    /**
     * @param value the unbilled work the line bills
     * @return this builder
     */
    public InvoiceItemDtoBuilder unbilledItemId(Integer value) {
      this.unbilledItemId = value;
      return this;
    }

    /**
     * @param value the item type
     * @return this builder
     */
    public InvoiceItemDtoBuilder itemType(String value) {
      this.itemType = value;
      return this;
    }

    /**
     * @param value the itemId
     * @return this builder
     */
    public InvoiceItemDtoBuilder itemId(Integer value) {
      this.itemId = value;
      return this;
    }

    /**
     * @param value the itemName
     * @return this builder
     */
    public InvoiceItemDtoBuilder itemName(String value) {
      this.itemName = value;
      return this;
    }

    /**
     * @param value the itemDescription
     * @return this builder
     */
    public InvoiceItemDtoBuilder itemDescription(String value) {
      this.itemDescription = value;
      return this;
    }

    /**
     * @param value the unit
     * @return this builder
     */
    public InvoiceItemDtoBuilder unit(String value) {
      this.unit = value;
      return this;
    }

    /**
     * @param value the quantity
     * @return this builder
     */
    public InvoiceItemDtoBuilder quantity(BigDecimal value) {
      this.quantity = value;
      return this;
    }

    /**
     * @param value the unitPrice
     * @return this builder
     */
    public InvoiceItemDtoBuilder unitPrice(BigDecimal value) {
      this.unitPrice = value;
      return this;
    }

    /**
     * @param value the totalPrice
     * @return this builder
     */
    public InvoiceItemDtoBuilder totalPrice(BigDecimal value) {
      this.totalPrice = value;
      return this;
    }

    /**
     * @param value the parentItemId
     * @return this builder
     */
    public InvoiceItemDtoBuilder parentItemId(Integer value) {
      this.parentItemId = value;
      return this;
    }

    /**
     * @param value the children
     * @return this builder
     */
    public InvoiceItemDtoBuilder children(List<InvoiceItemDto> value) {
      this.children = value;
      return this;
    }

    /**
     * @param value the taxRate
     * @return this builder
     */
    public InvoiceItemDtoBuilder taxRate(BigDecimal value) {
      this.taxRate = value;
      return this;
    }

    /**
     * @return the InvoiceItemDto
     */
    public InvoiceItemDto build() {
      return new InvoiceItemDto(
          id,
          invoiceId,
          itemType,
          itemId,
          itemName,
          itemDescription,
          unit,
          quantity,
          unitPrice,
          totalPrice,
          parentItemId,
          children,
          taxRate,
          unbilledItemId);
    }
  }
}
