package de.billery.pdf;

import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The line-item table and the totals of a document, as XHTML (#84, out of {@link
 * TemplateBasedPdfGenerator}). Groups print their sub-items indented, notes ({@code CUSTOM}) only
 * their text; with mixed VAT rates every line shows its rate (§ 14 Abs. 4 Nr. 8 UStG) and the
 * totals list the tax per rate. Mirrors the {@code line-items} and {@code totals} blocks of {@code
 * blockRegistry.ts}; {@code TemplateParityTest} compares both.
 */
final class ItemBlocks {

  /** Cell font of the line-item table when the block has no format settings. */
  private static final String DEFAULT_CELL_FONT = "font-size: 10.5pt; color: #1f2937;";

  /**
   * Renders the line-item table.
   *
   * @param mixedRates the document has lines with different VAT rates; the rate of each line must
   *     then be identifiable (§14 Abs. 4 Nr. 8 UStG), so a "USt." column is added when the template
   *     does not show one
   */
  static String renderLineItems(
      Map<String, Object> data,
      Map<String, Object> config,
      List<InvoiceItem> items,
      boolean mixedRates) {
    double fs = BlockConfig.fontSize(config, 10.5);
    String fc = BlockConfig.fontColor(config, "#1f2937");
    String tfs = BlockConfig.points(fs);

    List<Map<String, Object>> columns =
        (List<Map<String, Object>>)
            data.getOrDefault(
                "columns",
                Arrays.asList(
                    Map.of(
                        "key",
                        "description",
                        "label",
                        "Beschreibung",
                        "show",
                        true,
                        "width",
                        "50%"),
                    Map.of("key", "quantity", "label", "Menge", "show", true, "width", "15%"),
                    Map.of("key", "unit", "label", "Einheit", "show", true, "width", "10%"),
                    Map.of("key", "rate", "label", "Preis", "show", true, "width", "12%"),
                    Map.of("key", "amount", "label", "Gesamt", "show", true, "width", "13%")));

    List<Map<String, Object>> visibleColumns =
        columns.stream()
            .filter(col -> col.get("show") == null || (Boolean) col.get("show"))
            .collect(Collectors.toList());
    if (mixedRates && indexOfColumn(visibleColumns, "taxRate") < 0) {
      int amountIndex = indexOfColumn(visibleColumns, "amount");
      Map<String, Object> vatColumn = Map.of("key", "taxRate", "label", "USt.", "show", true);
      visibleColumns.add(amountIndex < 0 ? visibleColumns.size() : amountIndex, vatColumn);
    }

    StringBuilder html = new StringBuilder();
    html.append("<table style=\"width: 100%; border-collapse: collapse; margin-top: 20px;\">");
    html.append("<thead><tr>");

    String fontCss = "font-size: " + tfs + "; color: " + fc + ";";
    for (Map<String, Object> col : visibleColumns) {
      html.append(
              "<th style=\"background: #f3f4f6; text-align: left; padding: 12px; border-bottom: 2px solid #e5e7eb; ")
          .append(fontCss)
          .append("\">")
          .append(
              TemplateVariables.escapeHtml(
                  col.get("label") == null ? "" : String.valueOf(col.get("label"))))
          .append("</th>");
    }
    html.append("</tr></thead>");

    html.append("<tbody>");

    for (InvoiceItem item : items) {
      renderItemRow(html, item, visibleColumns, false, fontCss);
    }

    html.append("</tbody>");
    html.append("</table>");

    return html.toString();
  }

  static void renderItemRow(
      StringBuilder html,
      InvoiceItem item,
      List<Map<String, Object>> visibleColumns,
      boolean isChild,
      String fontCss) {
    boolean isNote = InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(item.getItemType());
    if (isNote) {
      renderNoteItemRow(html, item, visibleColumns, isChild);
    } else {
      renderPricedItemRow(html, item, visibleColumns, isChild, fontCss);
    }
    if (item.getChildren() != null) {
      for (InvoiceItem child : item.getChildren()) {
        renderItemRow(html, child, visibleColumns, true, fontCss);
      }
    }
  }

  /**
   * Renders a "Freitext" note row as a single merged cell that starts at the "Menge" column and
   * spans to the end of the table. The cell carries the description text with a light amber
   * background to mirror the editor's note tint. Pricing columns are intentionally absent — a note
   * has no quantity, unit or price.
   */
  static void renderNoteItemRow(
      StringBuilder html,
      InvoiceItem item,
      List<Map<String, Object>> visibleColumns,
      boolean isChild) {
    int n = visibleColumns.size();
    int mergeStart = indexOfColumn(visibleColumns, "quantity");
    if (mergeStart < 0) {
      mergeStart = 1;
    }
    if (mergeStart > n) {
      mergeStart = n;
    }
    int prefixCount = mergeStart;

    html.append("<tr>");

    String childIndent = isChild ? "padding-left: 32px;" : "";
    String labelStyle =
        "padding: 12px; border-bottom: 1px solid #f3f4f6; font-size: 13px; text-align: left;"
            + " color: #92400e; background: #fffbeb; vertical-align: top;"
            + " white-space: pre-wrap;"
            + " "
            + childIndent;
    String mergeStyle =
        "padding: 12px; border-bottom: 1px solid #f3f4f6; font-size: 13px; text-align: left;"
            + " color: #374151; background: #fffbeb; vertical-align: top;"
            + " white-space: pre-wrap;"
            + " "
            + childIndent;

    for (int i = 0; i < prefixCount; i++) {
      String key = (String) visibleColumns.get(i).get("key");
      Object value = getItemValue(item, key);
      String displayValue = value != null ? value.toString() : "";
      html.append("<td style=\"")
          .append(labelStyle)
          .append("\">")
          .append(TemplateVariables.escapeHtml(displayValue))
          .append("</td>");
    }

    int span = n - mergeStart;
    if (span < 1) {
      span = 1;
    }
    String description = item.getItemDescription() != null ? item.getItemDescription() : "";
    html.append("<td colspan=\"")
        .append(span)
        .append("\" style=\"")
        .append(mergeStyle)
        .append("\">")
        .append(TemplateVariables.escapeHtml(description))
        .append("</td>");

    html.append("</tr>");
  }

  /**
   * Renders a priced line (ARTICLE or SERVICE): one {@code <td>} per visible column. Identical to
   * the pre-note behaviour, factored out so {@link #renderItemRow} can dispatch on type.
   */
  static void renderPricedItemRow(
      StringBuilder html,
      InvoiceItem item,
      List<Map<String, Object>> visibleColumns,
      boolean isChild) {
    renderPricedItemRow(html, item, visibleColumns, isChild, DEFAULT_CELL_FONT);
  }

  /**
   * Renders one priced line-item row.
   *
   * @param fontCss font size and color from the block's format settings, applied to every cell
   */
  static void renderPricedItemRow(
      StringBuilder html,
      InvoiceItem item,
      List<Map<String, Object>> visibleColumns,
      boolean isChild,
      String fontCss) {
    html.append("<tr>");
    String descriptionStyle =
        isChild
            ? "padding: 8px 12px; border-bottom: 1px solid #f3f4f6; font-size: 12px; text-align: left; padding-left: 32px; color: #6b7280;"
            : "";
    for (Map<String, Object> col : visibleColumns) {
      String key = (String) col.get("key");
      Object value = getItemValue(item, key);
      boolean isCurrency = "rate".equals(key) || "amount".equals(key);
      boolean isNumeric = "quantity".equals(key) || "taxRate".equals(key) || isCurrency;
      String align = isNumeric ? "text-align: right;" : "text-align: left;";

      String displayValue;
      if (isCurrency && value instanceof BigDecimal amount) {
        displayValue = GermanFormat.money(amount);
      } else if ("quantity".equals(key) && value instanceof BigDecimal quantity) {
        displayValue = formatQuantity(quantity);
      } else if ("taxRate".equals(key) && value instanceof BigDecimal rate) {
        displayValue = formatPercent(rate);
      } else {
        displayValue = value != null ? value.toString() : "";
      }

      String cellStyle;
      if (isChild && "description".equals(key)) {
        cellStyle = descriptionStyle;
      } else {
        cellStyle = "padding: 12px; border-bottom: 1px solid #f3f4f6; " + fontCss + " " + align;
      }

      html.append("<td style=\"")
          .append(cellStyle)
          .append("\">")
          .append(TemplateVariables.escapeHtml(displayValue))
          .append("</td>");
    }
    html.append("</tr>");
  }

  /**
   * Returns the index of the first column whose key equals {@code key}, or {@code -1} if absent.
   * Used by {@link #renderNoteItemRow} to locate the "Menge" column.
   */
  static int indexOfColumn(List<Map<String, Object>> columns, String key) {
    for (int i = 0; i < columns.size(); i++) {
      if (key.equals(columns.get(i).get("key"))) {
        return i;
      }
    }
    return -1;
  }

  static Object getItemValue(InvoiceItem item, String key) {
    return switch (key) {
      case "description" -> item.getItemName();
      case "quantity" -> item.getQuantity();
      case "unit" -> item.getUnit();
      case "rate" -> item.getUnitPrice();
      case "amount" -> item.getTotalPrice();
      case "taxRate" -> item.getTaxRatePercent();
      default -> "";
    };
  }

  /**
   * Renders the totals: net, one VAT line per rate group, gross. A document without VAT
   * (Kleinunternehmer, reverse charge, tax-exempt) shows no VAT line but the legal note its
   * treatment requires; that note is printed even when the template hides the tax line, because the
   * invoice is incomplete without it.
   */
  static String renderTotals(
      Map<String, Object> data, Map<String, Object> config, Invoice invoice, VatBreakdown vat) {
    Boolean showTax = BlockConfig.flag(config, "showTax", true);
    String labelSubtotal =
        TemplateVariables.escapeHtml(BlockConfig.text(config, "labelSubtotal", "Zwischensumme"));
    String labelTax = TemplateVariables.escapeHtml(BlockConfig.text(config, "labelTax", "MwSt."));
    String labelTotal =
        TemplateVariables.escapeHtml(BlockConfig.text(config, "labelTotal", "Gesamtbetrag"));
    String alignment = BlockConfig.text(config, "alignment", "right");
    double totalFs = BlockConfig.fontSize(config, 10.5);
    String totalFc = BlockConfig.fontColor(config, "#1f2937");
    String totalSizePt = BlockConfig.points(Math.min(24, totalFs + 3));
    String tableMargin;
    if ("left".equals(alignment)) {
      tableMargin = "margin-left: 0; margin-right: auto;";
    } else if ("center".equals(alignment)) {
      tableMargin = "margin-left: auto; margin-right: auto;";
    } else {
      tableMargin = "margin-left: auto; margin-right: 0;";
    }
    TaxTreatment treatment = TaxTreatment.parse(invoice.getTaxTreatment());

    StringBuilder html = new StringBuilder();
    html.append("<div style=\"margin-top: 30px;\">");
    html.append("<table style=\"width: 300px; border-collapse: collapse; ")
        .append(tableMargin)
        .append("\">");

    String rowPt = BlockConfig.points(totalFs);
    appendTotalsRow(html, labelSubtotal, GermanFormat.money(vat.net()), rowPt);
    if (showTax && treatment.chargesVat()) {
      boolean mixed = vat.groups().size() > 1;
      for (VatBreakdown.Group group : vat.groups()) {
        String label =
            labelTax
                + " "
                + formatPercent(group.ratePercent())
                + (mixed ? " auf " + GermanFormat.money(group.net()) : "");
        appendTotalsRow(html, label, GermanFormat.money(group.tax()), rowPt);
      }
    }

    html.append("<tr style=\"border-top: 2px solid ").append(totalFc).append(";\">");
    html.append("<td style=\"padding: 12px 8px; font-size: ")
        .append(totalSizePt)
        .append("; font-weight: 800; color: ")
        .append(totalFc)
        .append(";\">")
        .append(labelTotal)
        .append("</td>");
    html.append("<td style=\"padding: 12px 8px; text-align: right; font-size: ")
        .append(totalSizePt)
        .append("; font-weight: 800; color: ")
        .append(totalFc)
        .append(";\">")
        .append(GermanFormat.money(vat.gross()))
        .append("</td>");
    html.append("</tr>");

    html.append("</table>");
    String note = treatment.legalNote(invoice.getTaxExemptionReason());
    if (!note.isEmpty()) {
      html.append("<p class=\"tax-note\" style=\"margin-top: 12px; font-size: 10pt;\">")
          .append(TemplateVariables.escapeHtml(note))
          .append("</p>");
    }
    html.append("</div>");

    return html.toString();
  }

  /**
   * Appends one label/amount row of the totals table.
   *
   * @param fontSize CSS font size from the block's format settings (e.g. {@code 10.5pt})
   */
  static void appendTotalsRow(StringBuilder html, String label, String value, String fontSize) {
    html.append("<tr><td style=\"padding: 8px; font-weight: 600; color: #6b7280; font-size: ")
        .append(fontSize)
        .append(";\">")
        .append(label)
        .append("</td><td style=\"padding: 8px; text-align: right; font-size: ")
        .append(fontSize)
        .append(";\">")
        .append(value)
        .append("</td></tr>");
  }

  /** "19 %" / "7 %"; decimals only when the rate has any. */
  static String formatPercent(BigDecimal rate) {
    return rate.stripTrailingZeros().toPlainString().replace('.', ',') + " %";
  }

  /** German quantity: "2", "1,5", "0,25" (no rounding to whole numbers). */
  static String formatQuantity(BigDecimal quantity) {
    return quantity.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  private ItemBlocks() {}
}
