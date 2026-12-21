package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.BillingSnapshot;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.document.DocumentType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Pins what the generator makes of a template's stored block JSON before it renders the blocks:
 * their order, the title an old template keeps in its header, unreadable JSON, and the title of
 * credit notes and billing-series documents (#84). Seen from outside, in the rendered XHTML.
 */
class TemplateBlockOrderAndTitleTest {

  private static final Pattern NAME = Pattern.compile("<strong>(\\w+)</strong><br/>");
  private static final Pattern TITLE = Pattern.compile("<h2 [^>]*>([^<]*)</h2>");

  private final TemplateBasedPdfGenerator generator = TestWiring.pdfGenerator();

  @Test
  void blocksRenderInTheirOrderNotInJsonOrder() {
    String html = render(blocks(name("C", "3"), name("A", "1"), name("B", "2")), invoice());

    assertEquals(List.of("A", "B", "C"), found(NAME, html));
  }

  /** A block without {@code order} counts as 0; blocks of equal order keep their JSON order. */
  @Test
  void missingOrderCountsAsZeroAndTiesKeepTheJsonOrder() {
    String withoutOrder =
        "{\"type\":\"address\",\"data\":{\"name\":\"X\"},\"config\":{\"showLabels\":false}}";

    String html =
        render(
            blocks(name("D", "1"), name("Y", "0"), withoutOrder, name("E", "1"), name("M", "-1")),
            invoice());

    assertEquals(List.of("M", "Y", "X", "D", "E"), found(NAME, html));
  }

  @Test
  void legacyHeaderTitleRendersLikeATitleOfTheMetaBlock() {
    String legacy =
        render(
            blocks(
                header("\"companyName\":\"Firma\",\"invoiceTitle\":\"Alt & Neu\"", "0"), meta("")),
            invoice());
    String current =
        render(
            blocks(
                header("\"companyName\":\"Firma\"", "0"), meta("\"invoiceTitle\":\"Alt & Neu\"")),
            invoice());

    assertEquals(List.of("Alt &amp; Neu"), found(TITLE, legacy));
    assertEquals(current, legacy);
  }

  /** The key decides, not its value: a title that was emptied on purpose stays empty. */
  @Test
  void legacyHeaderTitleNeverOverwritesTheMetaTitle() {
    String header = header("\"invoiceTitle\":\"Alt\"", "0");

    String kept = render(blocks(header, meta("\"invoiceTitle\":\"Eigener Titel\"")), invoice());
    String emptied = render(blocks(header, meta("\"invoiceTitle\":\"\"")), invoice());

    assertEquals(List.of("Eigener Titel"), found(TITLE, kept));
    assertEquals(List.of(), found(TITLE, emptied));
    assertFalse(kept.contains("Alt<"), kept);
  }

  /** The title is looked up after sorting: with several headers the last one in order counts. */
  @Test
  void theLastHeaderInOrderProvidesTheLegacyTitle() {
    String html =
        render(
            blocks(
                header("\"invoiceTitle\":\"Letzter\"", "2"),
                meta(""),
                header("\"invoiceTitle\":\"Erster\"", "1")),
            invoice());

    assertEquals(List.of("Letzter"), found(TITLE, html));
  }

  @Test
  void legacyTitleNeedsAMetaBlockWithData() {
    String header = header("\"invoiceTitle\":\"Alt\"", "0");
    String metaWithoutData = "{\"type\":\"invoice-meta\",\"order\":5}";

    assertFalse(render(blocks(header), invoice()).contains("Alt<"));
    String html = render(blocks(header, metaWithoutData), invoice());
    assertEquals(List.of(), found(TITLE, html));
    assertTrue(html.contains("class=\"invoice-meta-section\""), html);
  }

  /** The {@code layout} of old header blocks has no effect on the document. */
  @ParameterizedTest
  @ValueSource(strings = {"logo-left", "logo-right", "centered"})
  void legacyHeaderLayoutHasNoEffect(String layout) {
    String header = header("\"companyName\":\"Firma\"", "0");
    String legacy = header.replace("\"config\":{}", "\"config\":{\"layout\":\"" + layout + "\"}");
    assertNotEquals(header, legacy);

    assertEquals(
        render(blocks(header, meta("")), invoice()), render(blocks(legacy, meta("")), invoice()));
  }

  /** No blocks is an empty page, without a warning. */
  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "[]"})
  void missingOrEmptyJsonRendersAnEmptyPage(String json) {
    List<LogRecord> warnings = new ArrayList<>();

    String html = renderRecordingWarnings(json, warnings);

    assertEmptyPage(html);
    assertEquals(0, warnings.size());
  }

  /** Unreadable JSON renders no block at all, not those before the fault, and logs one warning. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "not json",
        "{\"type\":\"address\"}",
        "[{\"type\":\"address\",\"data\":{\"name\":\"A\"}},{\"type\":"
      })
  void invalidJsonRendersAnEmptyPageAndLogsAWarning(String json) {
    List<LogRecord> warnings = new ArrayList<>();

    String html = renderRecordingWarnings(json, warnings);

    assertEmptyPage(html);
    assertEquals(1, warnings.size());
    assertEquals(Level.WARNING, warnings.get(0).getLevel());
    assertTrue(
        warnings.get(0).getMessage().startsWith("Error parsing blocks JSON: "),
        warnings.get(0).getMessage());
  }

  /** Readable JSON with unusable content is an error for the caller, not an empty document. */
  @Test
  void unusableOrderOrNullListStaysAnError() {
    Invoice invoice = invoice();

    assertThrows(
        NullPointerException.class, () -> render(blocks(name("A", "null"), meta("")), invoice));
    assertThrows(
        ClassCastException.class, () -> render(blocks(name("A", "\"1\""), meta("")), invoice));
    assertThrows(NullPointerException.class, () -> render("null", invoice));
  }

  @Test
  void creditNoteReplacesTheTitleOfTheBorrowedTemplate() {
    Invoice creditNote = invoice();
    creditNote.setDocumentTypeId(DocumentType.CREDIT_NOTE);
    String header = header("\"invoiceTitle\":\"Rechnung\"", "0");

    for (String metaData : List.of("", "\"invoiceTitle\":\"Rechnung\"")) {
      String html = render(blocks(header, meta(metaData)), creditNote);
      assertEquals(List.of("Stornorechnung"), found(TITLE, html));
    }
  }

  /** Every meta block gets the title; one without data stays without. */
  @Test
  void creditNoteTitleReachesEveryMetaBlockWithData() {
    Invoice creditNote = invoice();
    creditNote.setDocumentTypeId(DocumentType.CREDIT_NOTE);

    String html =
        render(
            blocks(
                meta("\"invoiceTitle\":\"Eins\""),
                "{\"type\":\"invoice-meta\",\"order\":6}",
                meta("\"invoiceTitle\":\"Zwei\"")),
            creditNote);

    assertEquals(List.of("Stornorechnung", "Stornorechnung"), found(TITLE, html));
  }

  @ParameterizedTest
  @CsvSource({"ADVANCE,Abschlagsrechnung", "PARTIAL,Teilrechnung", "FINAL,Schlussrechnung"})
  void billingDocumentsCarryTheTitleOfTheirKind(BillingSnapshot.Kind kind, String title) {
    Invoice invoice = invoice();
    invoice.setBilling(billing(kind));
    String header = header("\"invoiceTitle\":\"Rechnung\"", "0");

    for (String metaData : List.of("", "\"invoiceTitle\":\"Rechnung\"")) {
      String html = render(blocks(header, meta(metaData)), invoice);
      assertEquals(List.of(title), found(TITLE, html));
    }
  }

  @ParameterizedTest
  @EnumSource(BillingSnapshot.Kind.class)
  void creditNoteOfABillingDocumentIsAStornorechnung(BillingSnapshot.Kind kind) {
    Invoice creditNote = invoice();
    creditNote.setDocumentTypeId(DocumentType.CREDIT_NOTE);
    creditNote.setBilling(billing(kind));

    String html = render(blocks(meta("\"invoiceTitle\":\"Rechnung\"")), creditNote);

    assertEquals(List.of("Stornorechnung"), found(TITLE, html));
  }

  @Test
  void otherDocumentsKeepTheTitleOfTheTemplate() {
    String html = render(blocks(meta("\"invoiceTitle\":\"Eigener Titel\"")), invoice());

    assertEquals(List.of("Eigener Titel"), found(TITLE, html));
  }

  private String render(String blocksJson, Invoice invoice) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setDocumentTypeId(DocumentType.INVOICE);
    template.setBlocks(blocksJson);
    template.setCssContent("");
    return generator.generateHtmlFromBlocks(
        template, invoice, TestFixtures.customer(), TestFixtures.owner(), List.of());
  }

  /**
   * Renders and collects the warnings of the package, whichever of its classes logs them.
   *
   * @param json the stored blocks
   * @param warnings receives the records of level WARNING and above
   * @return the XHTML
   */
  private String renderRecordingWarnings(String json, List<LogRecord> warnings) {
    Logger logger = Logger.getLogger("de.billery.pdf");
    Handler recorder =
        new Handler() {
          @Override
          public void publish(LogRecord entry) {
            if (entry.getLevel().intValue() >= Level.WARNING.intValue()) {
              warnings.add(entry);
            }
          }

          @Override
          public void flush() {
            // nothing is buffered
          }

          @Override
          public void close() {
            // nothing to release
          }
        };
    Level before = logger.getLevel();
    logger.setLevel(Level.WARNING);
    logger.addHandler(recorder);
    try {
      return render(json, invoice());
    } finally {
      logger.removeHandler(recorder);
      logger.setLevel(before);
    }
  }

  private static void assertEmptyPage(String html) {
    String body = html.substring(html.indexOf("<body>"));
    assertTrue(
        body.matches(
            "<body>\\n<div class=\"invoice-box\" style=\"[^\"]*\">\\n</div>\\n</body>\\n</html>"),
        body);
  }

  private static List<String> found(Pattern pattern, String html) {
    return pattern.matcher(html).results().map((MatchResult match) -> match.group(1)).toList();
  }

  private static Invoice invoice() {
    Invoice invoice = new Invoice();
    invoice.setDocumentTypeId(DocumentType.INVOICE);
    invoice.setDocumentNumber("RE-1");
    invoice.setInvoiceDate("2026-01-02");
    return invoice;
  }

  private static BillingSnapshot billing(BillingSnapshot.Kind kind) {
    return new BillingSnapshot(kind, new UUID(0, 1), List.of(1), List.of(), "Abrechnung");
  }

  private static String blocks(String... blocks) {
    return "[" + String.join(",", blocks) + "]";
  }

  /** An address block that shows nothing but a name. */
  private static String name(String name, String order) {
    return "{\"type\":\"address\",\"order\":"
        + order
        + ",\"data\":{\"name\":\""
        + name
        + "\"},\"config\":{\"showLabels\":false}}";
  }

  private static String header(String data, String order) {
    return "{\"type\":\"header\",\"order\":" + order + ",\"data\":{" + data + "},\"config\":{}}";
  }

  private static String meta(String data) {
    return "{\"type\":\"invoice-meta\",\"order\":5,\"data\":{" + data + "},\"config\":{}}";
  }
}
