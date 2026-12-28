package de.billery.document;

import de.billery.api.dto.DunningRequest;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.DunningErrorCode;
import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.data.Owner;
import de.billery.data.PartySnapshot;
import de.billery.pdf.GermanFormat;
import de.billery.pdf.TemplateBasedPdfGenerator;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.DunningRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.OwnerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payment reminders and dunning letters (#70). A dunning is created from an overdue invoice by a
 * click, never automatically, and is issued at once like a credit note: the letter text is resolved
 * and stored, the parties and the rendered HTML are frozen, and both the dunning and the invoice
 * get a history entry. It has no number of its own and changes nothing on the invoice: its fee is
 * printed on the letter only, payments are still recorded on the invoice.
 */
@Service
public class DunningService {

  /** Largest fee; {@code invoice.dunning_fee} is {@code DECIMAL(10,2)}. */
  static final BigDecimal MAX_FEE = new BigDecimal("99999999.99");

  /** Longest letter text, like a mail text. */
  static final int MAX_TEXT = 20_000;

  private final InvoiceLifecycleService lifecycle;
  private final DunningRepository dunnings;
  private final InvoiceRepository invoices;
  private final DocumentSnapshots snapshots;
  private final TemplateBasedPdfGenerator generator;
  private final CustomerRepository customers;
  private final OwnerRepository owners;
  private final DocumentHistoryRepository history;
  private final TransactionTemplate transactions;

  /**
   * Creates the service.
   *
   * @param lifecycle locks the invoice row and computes its open amount
   * @param dunnings the dunning rows
   * @param invoices loads the new row for rendering
   * @param snapshots freezes the parties and the rendered HTML
   * @param generator resolves the variables of the letter text
   * @param customers the buyer data of the party snapshot
   * @param owners the seller data of the party snapshot
   * @param history the audit trail of the dunning and the invoice
   * @param transactions runs the creation in one transaction
   */
  public DunningService(
      InvoiceLifecycleService lifecycle,
      DunningRepository dunnings,
      InvoiceRepository invoices,
      DocumentSnapshots snapshots,
      TemplateBasedPdfGenerator generator,
      CustomerRepository customers,
      OwnerRepository owners,
      DocumentHistoryRepository history,
      TransactionTemplate transactions) {
    this.lifecycle = lifecycle;
    this.dunnings = dunnings;
    this.invoices = invoices;
    this.snapshots = snapshots;
    this.generator = generator;
    this.customers = customers;
    this.owners = owners;
    this.history = history;
    this.transactions = transactions;
  }

  /**
   * Lists the dunnings of an invoice.
   *
   * @param invoiceId the invoice
   * @return its dunnings, lowest stage first
   * @throws DocumentNotFoundException if the invoice does not exist
   */
  public List<Dunning> list(int invoiceId) {
    if (invoices.findById(invoiceId) == null) {
      throw new DocumentNotFoundException(invoiceId);
    }
    return dunnings.findByInvoiceId(invoiceId);
  }

  /**
   * Creates a payment reminder or dunning letter for an overdue invoice, issued and frozen.
   *
   * @param invoiceId the overdue invoice
   * @param request stage, fee, new deadline and letter text
   * @return the new dunning
   * @throws DocumentNotFoundException if the invoice does not exist
   * @throws BadRequestException for a missing or unknown stage, an invalid fee, a deadline not
   *     after today or a text that is too long
   * @throws DocumentStateException if the invoice is not open and overdue, has nothing open, or
   *     already has this or a higher stage
   * @throws de.billery.pdf.MissingConfigurationException if no company data or dunning template is
   *     configured; nothing is created then
   */
  public Dunning create(int invoiceId, DunningRequest request) {
    return transactions.execute(status -> doCreate(invoiceId, request, LocalDate.now()));
  }

  private Dunning doCreate(int invoiceId, DunningRequest request, LocalDate today) {
    Invoice invoice = lifecycle.require(invoiceId); // locks the row, 404 first
    requireOverdue(invoice, today);
    DunningStage stage = checkedStage(request);
    Integer highest = highestStage(invoiceId);
    if (highest != null && stage.level() <= highest) {
      throw new DocumentStateException(
          DunningErrorCode.STAGE_NOT_HIGHER.with("stage", DunningStage.fromLevel(highest).title()));
    }
    BigDecimal fee = checkedFee(request.fee());
    if (request.dueDate() == null || !request.dueDate().isAfter(today)) {
      throw new BadRequestException(DunningErrorCode.DUE_DATE_INVALID.with());
    }
    String text = request.text() == null ? "" : request.text();
    if (text.length() > MAX_TEXT) {
      throw new BadRequestException(DunningErrorCode.TEXT_TOO_LONG.with("max", MAX_TEXT));
    }
    BigDecimal open = lifecycle.grossAmount(invoice).subtract(lifecycle.paidAmount(invoiceId));
    if (open.signum() <= 0) {
      throw new DocumentStateException(DunningErrorCode.NOTHING_OPEN.with());
    }

    int id =
        dunnings.insert(
            new DunningRepository.NewDunning(
                invoiceId,
                invoice.getCustomerId(),
                invoice.getTaxRate(),
                invoice.getTaxTreatment(),
                stage,
                today,
                request.dueDate(),
                fee,
                open));
    Invoice letter = invoices.findById(id);
    Owner seller = owners.findOwner();
    PartySnapshot original = PartySnapshot.fromJson(invoice.getPartySnapshot());
    if (seller != null && original != null && original.seller() != null) {
      seller.setIban(original.seller().iban());
    }
    snapshots.freezeParties(
        letter, PartySnapshot.capture(seller, customers.findById(invoice.getCustomerId())));
    // The text the customer reads is stored as it is printed (GoBD), not as a template.
    String resolved = generator.resolvePlainText(text, letter);
    dunnings.updateNotes(id, resolved);
    letter.setNotes(resolved);
    snapshots.freezeSnapshot(letter);

    Dunning dunning = dunnings.findById(id);
    String invoiceRef =
        invoice.getFormattedInvoiceNumber() + " vom " + GermanFormat.date(invoice.getInvoiceDate());
    history.log(
        id, DocumentHistoryRepository.ACTION_CREATED, stage.title() + " zu Rechnung " + invoiceRef);
    history.log(
        invoiceId,
        DocumentHistoryRepository.ACTION_DUNNING_CREATED,
        stage.title()
            + " vom "
            + GermanFormat.date(today)
            + "; offen "
            + GermanFormat.money(open)
            + "; Mahngebühr "
            + GermanFormat.money(fee)
            + "; zahlbar bis "
            + GermanFormat.date(request.dueDate()));
    return dunning;
  }

  /**
   * An invoice may be dunned when it is issued, open and past its due date: the same rule as the
   * list filter {@code overdue} ({@code InvoiceListQuery}) and {@code isInvoiceOverdue} in {@code
   * frontend/src/utils/documentStatus.ts}.
   */
  private static void requireOverdue(Invoice invoice, LocalDate today) {
    int status = invoice.getDocumentStatusId();
    String due = invoice.getDueDate();
    boolean overdue =
        DocumentType.isInvoice(invoice.getDocumentTypeId())
            && (status == DocumentStatus.SENT || status == DocumentStatus.PARTIALLY_PAID)
            && due != null
            && !due.isEmpty()
            && LocalDate.parse(due).isBefore(today);
    if (!overdue) {
      throw new DocumentStateException(DunningErrorCode.NOT_OVERDUE.with());
    }
  }

  private static DunningStage checkedStage(DunningRequest request) {
    if (request == null || request.stage() == null) {
      throw new BadRequestException(DunningErrorCode.REQUEST_MISSING.with());
    }
    DunningStage stage = DunningStage.fromLevel(request.stage());
    if (stage == null) {
      throw new BadRequestException(DunningErrorCode.STAGE_INVALID.with());
    }
    return stage;
  }

  /**
   * Checks a fee: {@code null} means none; otherwise 0 to {@link #MAX_FEE} with at most two
   * decimals.
   *
   * @param fee the fee
   * @return the fee with scale 2
   * @throws BadRequestException if it is out of range
   */
  static BigDecimal checkedFee(BigDecimal fee) {
    if (fee == null) {
      return BigDecimal.ZERO.setScale(2);
    }
    if (fee.signum() < 0 || fee.compareTo(MAX_FEE) > 0 || fee.stripTrailingZeros().scale() > 2) {
      throw new BadRequestException(
          DunningErrorCode.FEE_INVALID.with("max", GermanFormat.money(MAX_FEE)));
    }
    return fee.setScale(2);
  }

  private Integer highestStage(int invoiceId) {
    return dunnings.findByInvoiceId(invoiceId).stream()
        .map(d -> d.stage().level())
        .max(Integer::compare)
        .orElse(null);
  }
}
