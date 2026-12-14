package de.billery.statistics;

import de.billery.data.Article;
import de.billery.data.BillingSnapshot;
import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.InvoiceItem;
import de.billery.document.DocumentType;
import de.billery.repository.PostCalculationRepository.Entry;
import de.billery.statistics.PostCalculation.ComparisonLine;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Matches one job's item trees. Each planned and invoiced line contributes exactly once. */
final class JobComparison {
  private final Map<Integer, Article> catalog;
  private final Map<String, InvoiceItem> plan = new LinkedHashMap<>();
  private final Map<Key, Deque<String>> available = new HashMap<>();
  private final Map<String, ComparisonLine> matched = new HashMap<>();
  private final List<ComparisonLine> added = new ArrayList<>();

  JobComparison(Map<Integer, Article> catalog) {
    this.catalog = catalog;
  }

  /** Conversion recreates item IDs. Match siblings by catalog identity or, for free lines, name. */
  private record Key(String parent, InvoiceItem.ItemType type, int id, String name, String unit) {
    static Key from(String parent, InvoiceItem item) {
      return new Key(
          parent,
          item.getItemTypeEnum(),
          item.getItemId(),
          item.getItemId() > 0 ? "" : normalized(item.getItemName()),
          normalized(item.getUnit()));
    }
  }

  private static String normalized(String text) {
    return text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
  }

  PostCalculation compare(
      List<Entry> bills, Map<Integer, List<InvoiceItem>> trees, boolean detail) {
    Entry source = bills.getFirst();
    index("", trees.getOrDefault(source.planId(), List.of()));
    boolean settled =
        bills.stream().anyMatch(e -> e.billing() == null || e.billing().kind() == Kind.FINAL);
    for (Entry entry : bills) {
      BillingSnapshot snapshot = entry.billing();
      boolean advance = snapshot != null && snapshot.kind() == Kind.ADVANCE;
      if (advance && settled) {
        // Final lines include the full remaining work before deducting the advance.
        continue;
      }
      boolean exact = !advance && snapshot != null && source.planType() == DocumentType.OFFER;
      // The stage copies roots in offer order, even when the selection was clicked in reverse.
      List<Integer> positions = exact ? snapshot.positions().stream().sorted().toList() : List.of();
      List<InvoiceItem> lines = trees.getOrDefault(entry.invoiceId(), List.of());
      for (int i = 0; i < lines.size(); i++) {
        String position = i < positions.size() ? positions.get(i).toString() : null;
        assign(lines.get(i), entry.invoiceNumber(), "", position, !exact && !advance, advance);
      }
    }
    List<ComparisonLine> rows = new ArrayList<>();
    plan.forEach(
        (position, item) -> {
          ComparisonLine actual = matched.get(position);
          rows.add(actual != null ? actual : line(position, item, null, null, false));
        });
    rows.addAll(added);
    return total(source, bills, settled, rows, detail);
  }

  private void index(String parent, List<InvoiceItem> items) {
    for (int i = 0; i < items.size(); i++) {
      InvoiceItem item = items.get(i);
      if (item.getItemTypeEnum() == InvoiceItem.ItemType.CUSTOM) {
        continue;
      }
      String position = parent + (i + 1);
      plan.put(position, item);
      available.computeIfAbsent(Key.from(parent, item), key -> new ArrayDeque<>()).add(position);
      if (item.getChildren() != null) {
        index(position + ".", item.getChildren());
      }
    }
  }

  /** Prefer an exact offer position on staged documents. Extras have no planned counterpart. */
  private void assign(
      InvoiceItem item,
      String number,
      String parent,
      String original,
      boolean byKey,
      boolean advance) {
    if (item.getItemTypeEnum() == InvoiceItem.ItemType.CUSTOM) {
      return;
    }
    Deque<String> candidates = byKey ? available.get(Key.from(parent, item)) : null;
    String position = candidates == null ? original : candidates.pollFirst();
    boolean paired =
        position != null && plan.containsKey(position) && !matched.containsKey(position);
    if (paired) {
      matched.put(position, line(position, plan.get(position), item, number, false));
    } else {
      added.add(line(null, null, item, number, advance));
    }
    if (item.getChildren() != null) {
      String prefix = paired ? position + "." : "";
      for (int i = 0; i < item.getChildren().size(); i++) {
        assign(
            item.getChildren().get(i),
            number,
            prefix,
            paired && !byKey ? prefix + (i + 1) : null,
            paired && byKey,
            advance);
      }
    }
  }

  private ComparisonLine line(
      String position, InvoiceItem before, InvoiceItem after, String number, boolean advance) {
    InvoiceItem label = after == null ? before : after;
    BigDecimal planned = before == null ? BigDecimal.ZERO : before.getTotalPrice();
    BigDecimal billed = after == null ? BigDecimal.ZERO : after.getTotalPrice();
    boolean article = after != null && after.isArticle();
    BigDecimal cost = article ? purchase(after) : null;
    return new ComparisonLine(
        position,
        label.getItemName(),
        label.getUnit(),
        number,
        before == null ? null : before.getQuantity(),
        after == null ? null : after.getQuantity(),
        planned,
        billed,
        billed.subtract(planned),
        cost,
        cost == null ? null : billed.subtract(cost),
        article && cost == null,
        advance);
  }

  /**
   * Zero is also the catalog's default for an unspecified purchase value. Never guess a unit
   * conversion.
   */
  private BigDecimal purchase(InvoiceItem item) {
    Article article = catalog.get(item.getItemId());
    if (article == null
        || article.getPurchaseValue().signum() <= 0
        || !normalized(article.getUnit()).equals(normalized(item.getUnit()))) {
      return null;
    }
    return InvoiceItem.lineTotal(item.getQuantity(), article.getPurchaseValue());
  }

  private static PostCalculation total(
      Entry source,
      List<Entry> bills,
      boolean settled,
      List<ComparisonLine> lines,
      boolean detail) {
    BigDecimal planned = BigDecimal.ZERO;
    BigDecimal billed = BigDecimal.ZERO;
    BigDecimal cost = BigDecimal.ZERO;
    BigDecimal margin = BigDecimal.ZERO;
    int missing = 0;
    for (ComparisonLine line : lines) {
      planned = planned.add(line.planned());
      billed = billed.add(line.invoiced());
      if (line.missingCost()) {
        missing++;
      }
      if (line.purchase() != null) {
        cost = cost.add(line.purchase());
        margin = margin.add(line.articleMargin());
      }
    }
    boolean complete = missing == 0 && lines.stream().anyMatch(line -> line.purchase() != null);
    return new PostCalculation(
        source.planId(),
        source.planNumber(),
        source.customer(),
        bills.getLast().date(),
        bills.size(),
        settled,
        planned,
        billed,
        billed.subtract(planned),
        complete ? cost : null,
        complete ? margin : null,
        missing,
        detail ? lines : List.of());
  }
}
