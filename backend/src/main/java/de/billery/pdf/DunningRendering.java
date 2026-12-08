package de.billery.pdf;

import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentType;
import de.billery.document.DunningStage;
import de.billery.repository.DunningRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * What a dunning (#70) adds to the render path. A dunning has no lines and no number of its own, so
 * before {@link TemplateBasedPdfGenerator} renders one:
 *
 * <ul>
 *   <li>the dunning variables ({@code {{mahnstufe}}}, {@code {{offener_betrag}}}, …) are resolved
 *       in the template's blocks ({@link #withValues}) or in a plain text ({@link #resolve});
 *   <li>{@code {{betrag}}} means the amount asked for (open amount plus the fees of this and the
 *       earlier letters), not the row's own gross amount of 0,00 €;
 *   <li>the document is rendered from a copy that carries the dunned invoice's number ({@link
 *       #renderCopy}), so the number, {@code {{rechnungsnummer}}} and {@code {{verwendungszweck}}}
 *       name the invoice to pay.
 * </ul>
 *
 * Every method passes other documents through unchanged. On other documents the dunning variables
 * are unknown and removed like any misspelled one.
 */
@Component
public class DunningRendering {

  private static final String STAGE = "mahnstufe";
  private static final String GROSS = "betrag";

  private final DunningRepository dunnings;

  /**
   * Creates the component.
   *
   * @param dunnings reads the dunning data of a document
   */
  public DunningRendering(DunningRepository dunnings) {
    this.dunnings = dunnings;
  }

  /**
   * Loads the dunning data of a document.
   *
   * @param doc the document
   * @return its dunning data, or {@code null} if it is no dunning
   */
  public Dunning view(Invoice doc) {
    if (doc == null || doc.getDocumentTypeId() != DocumentType.DUNNING) {
      return null;
    }
    return dunnings.findById(doc.getId());
  }

  /**
   * The values of the dunning variables, in German format.
   *
   * @param d the dunning
   * @return variable name (without braces) to value
   */
  static Map<String, String> values(Dunning d) {
    Map<String, String> values = new LinkedHashMap<>();
    values.put(STAGE, d.stage().title());
    values.put("offener_betrag", GermanFormat.money(d.openAmount()));
    values.put("mahngebuehr", GermanFormat.money(d.fee()));
    values.put("bisherige_mahngebuehren", GermanFormat.money(d.previousFees()));
    values.put("mahnbetrag", GermanFormat.money(d.total()));
    values.put(GROSS, GermanFormat.money(d.total()));
    values.put("gross_amount", GermanFormat.money(d.total()));
    values.put("bezug_rechnungsnummer", nullToEmpty(d.invoiceNumber()));
    values.put("bezug_rechnungsdatum", GermanFormat.date(d.invoiceDate()));
    values.put("bezug_faelligkeitsdatum", GermanFormat.date(d.invoiceDueDate()));
    return values;
  }

  /**
   * Resolves the dunning variables of a plain text (a mail or the letter text); other variables are
   * left for the generator.
   *
   * @param d the dunning, or {@code null} for another document
   * @param text the text
   * @return the text with the dunning variables resolved
   */
  public static String resolve(Dunning d, String text) {
    if (d == null || text == null || !text.contains("{{")) {
      return text;
    }
    return replace(text, values(d), false);
  }

  /**
   * Returns a copy of the template whose blocks have the dunning variables resolved. The values are
   * JSON-escaped here; the generator HTML-escapes the block fields as usual.
   *
   * @param d the dunning, or {@code null} for another document
   * @param template the template to render with
   * @return the copy, or the template itself for another document
   */
  public static InvoiceTemplate withValues(Dunning d, InvoiceTemplate template) {
    if (d == null || template == null || template.getBlocks() == null) {
      return template;
    }
    return withBlocks(template, replace(template.getBlocks(), values(d), true));
  }

  /**
   * Resolves the dunning variables of a template with sample values, for the template editor's
   * preview of a dunning template without a document.
   *
   * @param template the dunning template
   * @return the copy with sample values
   */
  public static InvoiceTemplate withSampleValues(InvoiceTemplate template) {
    LocalDate today = LocalDate.now();
    Dunning sample =
        new Dunning(
            0,
            0,
            DunningStage.FIRST,
            today,
            today.plusDays(7),
            new BigDecimal("5.00"),
            new BigDecimal("2.50"),
            new BigDecimal("297.50"),
            "MUSTER-0001",
            today.minusDays(30),
            today.minusDays(16),
            null);
    return withValues(sample, template);
  }

  /**
   * Returns a render-local copy of a dunning that carries the dunned invoice's number. Never saved.
   *
   * @param d the dunning, or {@code null} for another document
   * @param doc the stored document
   * @return the copy, or {@code doc} itself for another document
   */
  public static Invoice renderCopy(Dunning d, Invoice doc) {
    if (d == null) {
      return doc;
    }
    Invoice copy =
        new Invoice(
            doc.getId(),
            doc.getCustomerId(),
            doc.getInvoiceDate(),
            doc.getDueDate(),
            doc.getTotalPrice(),
            doc.getTaxRate(),
            doc.getPaidDate(),
            doc.getNotes(),
            d.invoiceNumber(),
            doc.getVersion(),
            doc.getIsLatest(),
            doc.getDocumentTypeId(),
            doc.getDocumentStatusId(),
            doc.getVersionGroupId(),
            doc.getWorkStartDate(),
            doc.getWorkEndDate(),
            doc.getParentInvoiceId(),
            doc.getPeriodId(),
            doc.getConvertedToInvoiceId(),
            doc.getOfferValidUntil(),
            doc.getCostCalculationBasis(),
            doc.getTermsAndConditions(),
            doc.getArchived());
    copy.setTemplateId(doc.getTemplateId());
    copy.setTaxTreatment(doc.getTaxTreatment());
    copy.setTaxExemptionReason(doc.getTaxExemptionReason());
    copy.setPartySnapshot(doc.getPartySnapshot());
    return copy;
  }

  /** Replaces {@code {{name}}} and {@code {{ name }}} of the given variables. */
  private static String replace(String text, Map<String, String> values, boolean json) {
    String result = text;
    for (Map.Entry<String, String> entry : values.entrySet()) {
      Pattern pattern =
          Pattern.compile("\\{\\{\\s*" + Pattern.quote(entry.getKey()) + "\\s*\\}\\}");
      String value = json ? jsonEscape(entry.getValue()) : entry.getValue();
      result = pattern.matcher(result).replaceAll(Matcher.quoteReplacement(value));
    }
    return result;
  }

  /** Escapes a value for the inside of a JSON string. */
  static String jsonEscape(String value) {
    StringBuilder out = new StringBuilder(value.length());
    for (char c : value.toCharArray()) {
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    return out.toString();
  }

  private static InvoiceTemplate withBlocks(InvoiceTemplate template, String blocks) {
    InvoiceTemplate copy = new InvoiceTemplate();
    copy.setId(template.getId());
    copy.setName(template.getName());
    copy.setDocumentTypeId(template.getDocumentTypeId());
    copy.setHtmlContent(template.getHtmlContent());
    copy.setHeaderHtml(template.getHeaderHtml());
    copy.setFooterHtml(template.getFooterHtml());
    copy.setIsDefault(template.getIsDefault());
    copy.setDocumentSpecific(template.isDocumentSpecific());
    copy.setCssContent(template.getCssContent());
    copy.setBlocks(blocks);
    copy.setMarginTopMm(template.getMarginTopMm());
    copy.setMarginRightMm(template.getMarginRightMm());
    copy.setMarginBottomMm(template.getMarginBottomMm());
    copy.setMarginLeftMm(template.getMarginLeftMm());
    return copy;
  }

  private static String nullToEmpty(String value) {
    return value != null ? value : "";
  }
}
