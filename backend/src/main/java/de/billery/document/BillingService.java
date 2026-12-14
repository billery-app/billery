package de.billery.document;

import static de.billery.api.error.RequestErrorCode.*;

import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** An accepted offer is the serialisation point for all billing decisions for this job. */
@Service
public class BillingService {
  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final PaymentRepository payments;
  private final DocumentHistoryRepository history;
  private final DocumentService documents;
  private final TransactionTemplate transactions;

  public BillingService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      PaymentRepository payments,
      DocumentHistoryRepository history,
      DocumentService documents,
      TransactionTemplate transactions) {
    this.invoices = invoices;
    this.items = items;
    this.payments = payments;
    this.history = history;
    this.documents = documents;
    this.transactions = transactions;
  }

  /** A compact link to a stage, including payments net of reversals. */
  public record Stage(
      int id, Kind kind, String number, int status, BigDecimal gross, BigDecimal paid) {}

  /** One offer's totals, available root positions and most recent stages. */
  public record Summary(
      BigDecimal agreedNet,
      BigDecimal remainingNet,
      BigDecimal paidGross,
      List<Integer> available,
      List<Stage> stages,
      int total,
      boolean openAdvances,
      boolean refundDue,
      boolean closed,
      boolean draft,
      String revision) {}

  private record Account(Summary summary, BillingCalculation calculation, LocalDate latest) {}

  /** Read the same consistent account used to price a new draft. */
  public Summary summary(int id, int page) {
    if (page < 0 || page > 10_000) {
      throw new DocumentStateException(BILLING_INVALID.with());
    }
    return transactions.execute(
        status -> account(requireOffer(id), invoices.stages(id), page).summary());
  }

  /** Retries with the original key return the original document, even after it was issued. */
  public Invoice create(int id, BillingRequest request) {
    return transactions.execute(
        status -> {
          Invoice offer = requireOffer(id);
          List<Invoice> stages = invoices.stages(id);
          if (request == null || request.requestId() == null || request.kind() == null) {
            throw new DocumentStateException(BILLING_INVALID.with());
          }

          for (Invoice stage : stages) {
            if (stage.getBilling().requestId().equals(request.requestId())) {
              return stage;
            }
          }
          Account account = account(offer, stages, 0);
          validate(offer, request, account);
          return save(offer, request, account.calculation().calculate(request));
        });
  }

  private Invoice requireOffer(int id) {
    Invoice offer = invoices.forUpdate(id);
    if (offer == null) {
      throw new DocumentNotFoundException(id);
    }
    if (offer.getDocumentTypeId() != DocumentType.OFFER
        || (offer.getDocumentStatusId() != DocumentStatus.ACCEPTED
            && offer.getDocumentStatusId() != DocumentStatus.CONVERTED)) {
      throw new DocumentStateException(BILLING_SOURCE.with());
    }
    return offer;
  }

  private void validate(Invoice offer, BillingRequest request, Account account) {
    Summary summary = account.summary();
    if (summary.closed()) {
      throw new DocumentStateException(BILLING_CLOSED.with());
    }
    if (summary.draft()) {
      throw new DocumentStateException(BILLING_DRAFT.with());
    }
    if (summary.refundDue()) {
      throw new DocumentStateException(BILLING_REFUND.with());
    }
    if (request.kind() == Kind.FINAL && summary.openAdvances()) {
      throw new DocumentStateException(BILLING_OPEN.with());
    }
    if (!summary.revision().equals(request.revision())) {
      throw new DocumentStateException(BILLING_STALE.with());
    }
    TaxTreatment treatment = TaxTreatment.parse(offer.getTaxTreatment());
    if (offer.isArchived()
        || !offer.isLatest()
        || documents.draftTreatment(treatment) != treatment) {
      throw new DocumentStateException(BILLING_SOURCE.with());
    }
    LocalDate date = request.invoiceDate();
    if (date == null
        || request.workStartDate() == null
        || date.isBefore(account.latest())
        || request.dueDate() != null && request.dueDate().isBefore(date)
        || request.workEndDate() != null
            && request.workEndDate().isBefore(request.workStartDate())) {
      throw new DocumentStateException(BILLING_INVALID.with());
    }
  }

  /** One batch for the item trees and one for the payment sums. No history is lost on archive. */
  private Account account(Invoice offer, List<Invoice> stages, int page) {
    List<Integer> ids = new ArrayList<>(stages.stream().map(Invoice::getId).toList());
    Map<Integer, BigDecimal> paid = payments.sumsByInvoiceIds(ids);
    ids.add(offer.getId());
    Map<Integer, List<InvoiceItem>> trees = items.findGroupedByInvoiceIds(ids);
    List<InvoiceItem> roots = trees.getOrDefault(offer.getId(), List.of());
    BillingCalculation calculation = new BillingCalculation(offer, roots);
    StringBuilder revision =
        new StringBuilder().append(offer.getCustomerId()).append(offer.getTaxTreatment());

    for (InvoiceItem item : roots) {
      revision.append('/').append(item.getId());
    }
    List<Stage> entries = new ArrayList<>();
    boolean closed = offer.getDocumentStatusId() == DocumentStatus.CONVERTED;
    boolean open = false;
    boolean draft = false;
    boolean refund = false;
    LocalDate latest = LocalDate.parse(offer.getInvoiceDate());
    BigDecimal received = BigDecimal.ZERO;
    for (Invoice stage : stages) {
      VatBreakdown vat =
          VatCalculator.receivable(stage, trees.getOrDefault(stage.getId(), List.of()));
      BigDecimal sum = paid.getOrDefault(stage.getId(), BigDecimal.ZERO);
      int status = stage.getDocumentStatusId();
      Kind kind = stage.getBilling().kind();
      revision.append(':').append(stage.getId()).append('/').append(status);
      entries.add(
          new Stage(stage.getId(), kind, stage.getDocumentNumber(), status, vat.gross(), sum));
      if (status == DocumentStatus.CANCELLED) {
        refund |= sum.signum() != 0;
        continue;
      }
      received = received.add(sum);
      draft |= status == DocumentStatus.DRAFT;
      closed |= kind == Kind.FINAL;
      if (kind == Kind.FINAL) {
        continue;
      }
      LocalDate date = LocalDate.parse(stage.getInvoiceDate());
      if (date.isAfter(latest)) {
        latest = date;
      }
      if (kind == Kind.ADVANCE) {
        open |= status != DocumentStatus.PAID || sum.compareTo(vat.gross()) != 0;
        if (stage.getPaidDateAsLocalDate() != null
            && stage.getPaidDateAsLocalDate().isAfter(latest)) {
          latest = stage.getPaidDateAsLocalDate();
        }
      }
      calculation.include(stage, vat);
    }
    Summary summary =
        new Summary(
            offer.getTotalPrice(),
            closed ? BigDecimal.ZERO : calculation.remaining().net(),
            received,
            calculation.available(),
            entries.reversed().stream().skip(page * 20L).limit(20).toList(),
            entries.size(),
            open,
            refund,
            closed,
            draft,
            UUID.nameUUIDFromBytes(revision.toString().getBytes(StandardCharsets.UTF_8))
                .toString());
    return new Account(summary, calculation, latest);
  }

  private Invoice save(Invoice offer, BillingRequest request, BillingCalculation.Draft draft) {
    Invoice invoice = new Invoice();
    invoice.setDocumentTypeId(
        request.kind() == Kind.FINAL ? DocumentType.FINAL_INVOICE : DocumentType.PARTED_INVOICE);
    invoice.setCustomerId(offer.getCustomerId());
    invoice.setInvoiceDate(request.invoiceDate().toString());
    invoice.setWorkStartDate(request.workStartDate().toString());
    if (request.workEndDate() != null) {
      invoice.setWorkEndDate(request.workEndDate().toString());
    }
    if (request.dueDate() != null) {
      invoice.setDueDate(request.dueDate().toString());
    }
    invoice.setTaxRate(offer.getTaxRate());
    invoice.setTaxTreatment(offer.getTaxTreatment());
    invoice.setTaxExemptionReason(offer.getTaxExemptionReason());
    invoice.setParentInvoiceId(offer.getId());
    invoice.setBilling(draft.snapshot());
    invoice.setTotalPrice(draft.net());
    invoices.save(invoice);
    invoice.setVersionGroupId(invoice.getId());
    invoices.update(invoice);
    items.copyRoots(draft.items(), invoice.getId(), line -> {});
    history.log(
        invoice.getId(),
        DocumentHistoryRepository.ACTION_CREATED,
        "Aus " + offer.getDocumentNumber());
    return invoice;
  }
}
