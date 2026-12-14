package de.billery.document;

import static de.billery.api.error.RequestErrorCode.BILLING_EXCESS;
import static de.billery.api.error.RequestErrorCode.BILLING_INVALID;

import de.billery.data.BillingSnapshot;
import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pure calculation against the offer and its active stages, under the offer lock. */
final class BillingCalculation {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY);
  private final Invoice offer;
  private final List<InvoiceItem> roots;
  private final TaxTreatment treatment;
  private final Set<Integer> completed = new HashSet<>();
  private final List<VatBreakdown.Group> advances = new ArrayList<>();
  private final List<String> statements = new ArrayList<>();

  BillingCalculation(Invoice offer, List<InvoiceItem> roots) {
    this.offer = offer;
    this.roots = roots;
    treatment = TaxTreatment.parse(offer.getTaxTreatment());
  }

  /** Include only active stages. A partial invoice permanently removes its work from the base. */
  void include(Invoice stage, VatBreakdown vat) {
    boolean advance = stage.getBilling().kind() == Kind.ADVANCE;
    if (advance) {
      advances.addAll(vat.groups());
    } else {
      completed.addAll(stage.getBilling().positions());
    }
    StringBuilder statement =
        new StringBuilder()
            .append("\n\n")
            .append(advance ? "Abzüglich Abschlag " : "Separat abgerechnet ")
            .append(stage.getDocumentNumber())
            .append(" vom ")
            .append(DATE.format(LocalDate.parse(stage.getInvoiceDate())));
    if (advance && stage.getPaidDateAsLocalDate() != null) {
      statement.append(", bezahlt am ").append(DATE.format(stage.getPaidDateAsLocalDate()));
    }
    statements.add(statement.append("\n").append(detail(vat)).toString());
  }

  /** Amount still billable, irrespective of how much has been collected. */
  VatBreakdown remaining() {
    return balance(select(available()));
  }

  List<Integer> available() {
    List<Integer> positions = new ArrayList<>();

    for (int i = 1; i <= roots.size(); i++) {
      if (!completed.contains(i)) {
        positions.add(i);
      }
    }
    return positions;
  }

  private List<InvoiceItem> select(List<Integer> positions) {
    List<InvoiceItem> chosen = new ArrayList<>();

    for (int i = 1; i <= roots.size(); i++) {
      if (positions.contains(i)) {
        chosen.add(roots.get(i - 1));
      }
    }
    return chosen;
  }

  /** The header carries the new receivable. The final's lines still show the full work. */
  record Draft(BillingSnapshot snapshot, List<InvoiceItem> items, BigDecimal net) {}

  Draft calculate(BillingRequest request) {
    Kind kind = request.kind();
    List<Integer> selected = request.positions() == null ? List.of() : request.positions();
    List<BillingRequest.Extra> extras = request.extras() == null ? List.of() : request.extras();
    if (selected.stream().anyMatch(java.util.Objects::isNull)
        || !available().containsAll(selected)
        || new HashSet<>(selected).size() != selected.size()
        || kind != Kind.FINAL && !extras.isEmpty()
        || extras.size() > 100
        || kind != Kind.ADVANCE && (request.amount() != null || request.percent() != null)) {
      throw invalid();
    }

    List<InvoiceItem> lines;
    String reference = "Angebot " + offer.getDocumentNumber();
    if (kind == Kind.ADVANCE) {
      if (!selected.isEmpty()) {
        throw invalid();
      }
      lines = advance(request);
      List<VatBreakdown.Group> all = new ArrayList<>(advances);
      all.addAll(vat(lines).groups());
      check(VatCalculator.subtract(vat(select(available())), all, false));
      reference = "Abschlagsrechnung zu " + reference;
    } else {
      if (kind == Kind.FINAL && request.positions() == null) {
        selected = available();
      }
      lines = select(selected);
      if (kind == Kind.PARTIAL) {
        List<Integer> leftover = available();
        leftover.removeAll(selected);
        if (check(balance(select(leftover))).net().signum() == 0) {
          throw excess();
        }
        reference = "Teilrechnung zu " + reference;
      } else {
        for (BillingRequest.Extra extra : extras) {
          if (extra == null
              || extra.name() == null
              || extra.name().isBlank()
              || extra.name().length() > 255
              || !positive(extra.net())
              || treatment.chargesVat()
                  && (!VatCalculator.isAllowedRate(extra.rate()) || extra.rate().scale() > 2)) {
            throw invalid();
          }
          lines.add(
              line(
                  extra.name(),
                  extra.net(),
                  treatment.chargesVat() ? extra.rate() : BigDecimal.ZERO));
        }
        reference =
            "Schlussrechnung zu "
                + reference
                + "\n\nGesamtleistung dieser Rechnung\n"
                + detail(vat(lines))
                + String.join("", statements);
      }
    }
    VatBreakdown total = vat(lines);
    if (total.net().signum() <= 0 || total.net().precision() - total.net().scale() > 8) {
      throw invalid();
    }
    VatBreakdown due = kind == Kind.FINAL ? check(balance(lines)) : total;
    if (kind == Kind.FINAL) {
      reference += "\n\nRestbetrag\n" + detail(due);
    }
    BillingSnapshot snapshot =
        new BillingSnapshot(
            kind,
            request.requestId(),
            List.copyOf(selected),
            kind == Kind.FINAL ? List.copyOf(advances) : List.of(),
            reference);
    return new Draft(snapshot, lines, due.net());
  }

  /**
   * Split fixed amounts proportionately over remaining tax bases. The last group gets the cent
   * remainder.
   */
  private List<InvoiceItem> advance(BillingRequest request) {
    BigDecimal amount = request.amount();
    BigDecimal percent = request.percent();
    if ((amount == null) == (percent == null)) {
      throw invalid();
    }
    String description = "Abschlag für " + offer.getDocumentNumber();
    if (percent != null) {
      if (!positive(percent) || percent.compareTo(BigDecimal.valueOf(100)) > 0) {
        throw invalid();
      }
      amount =
          vat(roots).net().multiply(percent).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
      description = percent.toPlainString() + " % " + description;
    }
    if (!positive(amount)) {
      throw invalid();
    }
    VatBreakdown available = remaining();
    if (amount.compareTo(available.net()) > 0) {
      throw excess();
    }
    List<InvoiceItem> lines = new ArrayList<>();
    BigDecimal left = amount;
    BigDecimal base = available.net();
    for (VatBreakdown.Group group : available.groups()) {
      if (group.net().signum() <= 0) {
        continue;
      }
      BigDecimal part = left.multiply(group.net()).divide(base, 2, RoundingMode.HALF_UP);
      if (part.signum() > 0) {
        lines.add(line(description, part, group.ratePercent()));
      }
      left = left.subtract(part);
      base = base.subtract(group.net());
    }
    return lines;
  }

  private static InvoiceItem line(String text, BigDecimal net, BigDecimal rate) {
    InvoiceItem item = new InvoiceItem(0, 0, "service", 0, BigDecimal.ONE, net, net);
    item.setItemName(text);
    item.setItemDescription("");
    item.setUnit("Pauschale");
    item.setTaxRatePercent(rate);
    return item;
  }

  private VatBreakdown vat(List<InvoiceItem> items) {
    return VatCalculator.calculate(items, treatment);
  }

  private VatBreakdown balance(List<InvoiceItem> items) {
    return VatCalculator.subtract(vat(items), advances, false);
  }

  private static VatBreakdown check(VatBreakdown total) {

    for (VatBreakdown.Group group : total.groups()) {
      if (group.net().signum() < 0 || group.tax().signum() < 0) {
        throw excess();
      }
    }
    return total;
  }

  private static boolean positive(BigDecimal amount) {
    return amount != null
        && amount.signum() > 0
        && amount.scale() <= 2
        && amount.precision() - amount.scale() <= 8;
  }

  private static String detail(VatBreakdown vat) {
    StringBuilder result = new StringBuilder();
    for (VatBreakdown.Group group : vat.groups()) {
      result.append(
          String.format(
              Locale.GERMANY,
              "%,.2f € netto + %,.2f € USt (%s %%) = %,.2f € brutto",
              group.net(),
              group.tax(),
              group.ratePercent().stripTrailingZeros().toPlainString(),
              group.net().add(group.tax())));
      result.append("\n");
    }
    if (vat.groups().size() > 1) {
      result.append(
          String.format(
              Locale.GERMANY,
              "Summe %,.2f € netto + %,.2f € USt = %,.2f € brutto",
              vat.net(),
              vat.tax(),
              vat.gross()));
    }
    return result.toString().strip();
  }

  private static DocumentStateException invalid() {
    return new DocumentStateException(BILLING_INVALID.with());
  }

  private static DocumentStateException excess() {
    return new DocumentStateException(BILLING_EXCESS.with());
  }
}
