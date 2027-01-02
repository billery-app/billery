package de.billery.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Self-tests of {@link OfficeText}: the strict parsers and the checks that never print document
 * content or secrets. They pass before #75 is implemented.
 */
class OfficeTextTest {

  /** A synthetic secret that must never appear in a message. */
  private static final String SECRET = "Zq8Kx3VqLp-Geheim";

  static byte[] zip(Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue());
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  /** A minimal DOCX with the given paragraphs. */
  static byte[] docx(String... paragraphs) throws IOException {
    StringBuilder body = new StringBuilder();
    for (String p : paragraphs) {
      body.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(p).append("</w:t></w:r></w:p>");
    }
    Map<String, byte[]> entries = new LinkedHashMap<>();
    entries.put("[Content_Types].xml", "<Types/>".getBytes(StandardCharsets.UTF_8));
    entries.put(
        "word/document.xml",
        ("<w:document xmlns:w=\""
                + OfficeText.W
                + "\"><w:body><w:p/>"
                + body
                + "</w:body></w:document>")
            .getBytes(StandardCharsets.UTF_8));
    return zip(entries);
  }

  /** A minimal ODT with the given paragraphs (the first as a heading). */
  static byte[] odt(String... paragraphs) throws IOException {
    StringBuilder body = new StringBuilder();
    for (int i = 0; i < paragraphs.length; i++) {
      String tag = i == 0 ? "text:h" : "text:p";
      body.append('<').append(tag).append("><text:span>").append(paragraphs[i]);
      body.append("</text:span></").append(tag).append('>');
    }
    Map<String, byte[]> entries = new LinkedHashMap<>();
    entries.put("mimetype", OfficeText.ODT_MIME.getBytes(StandardCharsets.US_ASCII));
    entries.put(
        "content.xml",
        ("<office:document-content xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
                + " xmlns:text=\""
                + OfficeText.TEXT
                + "\"><office:body><office:text>"
                + body
                + "</office:text></office:body></office:document-content>")
            .getBytes(StandardCharsets.UTF_8));
    return zip(entries);
  }

  @Test
  void bothParsersReadTheSameParagraphs() throws IOException {
    List<String> fromDocx = OfficeText.docxParagraphs(docx("Titel", "Erster  Absatz", "Zweiter"));
    List<String> fromOdt = OfficeText.odtParagraphs(odt("Titel", "Erster Absatz", "Zweiter"));
    assertEquals(3, fromDocx.size());
    OfficeText.assertSameParagraphs(fromDocx, fromOdt, "Selbsttest DOCX/ODT");
    assertTrue(
        OfficeText.anyMatches(fromOdt, Pattern.compile("(?iu)erster absatz")), "Selbsttest Suche");
  }

  @Test
  void theParsersRefuseTheOtherFormat() throws IOException {
    byte[] docx = docx("Absatz");
    byte[] odt = odt("Absatz");
    assertThrows(AssertionFailedError.class, () -> OfficeText.docxParagraphs(odt));
    assertThrows(AssertionFailedError.class, () -> OfficeText.odtParagraphs(docx));
    assertThrows(
        AssertionFailedError.class,
        () -> OfficeText.docxParagraphs("kein zip".getBytes(StandardCharsets.UTF_8)));
    assertThrows(AssertionFailedError.class, () -> OfficeText.paragraphs("pdf", docx));
  }

  @Test
  void differentParagraphsFailWithoutShowingThem() throws IOException {
    List<String> expected = OfficeText.docxParagraphs(docx("Titel", "Konto " + SECRET));
    List<String> actual = OfficeText.odtParagraphs(odt("Titel", "Konto anders"));
    AssertionFailedError e =
        assertThrows(
            AssertionFailedError.class,
            () -> OfficeText.assertSameParagraphs(expected, actual, "Selbsttest"));
    assertFalse(e.getMessage().contains(SECRET), "the message shows a paragraph");
    assertFalse(e.getMessage().contains("Konto"), "the message shows a paragraph");
    assertTrue(e.getMessage().contains("Selbsttest"), "the message names the check");
    AssertionFailedError missing =
        assertThrows(
            AssertionFailedError.class,
            () ->
                OfficeText.assertParagraph(
                    actual, "Selbsttest Feld", Pattern.compile(Pattern.quote(SECRET))));
    assertFalse(missing.getMessage().contains(SECRET), "the message shows the pattern");
  }

  @Test
  void aSecretIsReportedByItsCheckIdOnly() throws IOException {
    Map<String, byte[]> parts = OfficeText.deepEntries(docx("Passwort " + SECRET), 3, "Paket");
    AssertionFailedError found =
        assertThrows(
            AssertionFailedError.class,
            () -> OfficeText.assertNoSecrets(Map.of("smtp-passwort", SECRET), parts, "Paket"));
    assertFalse(found.getMessage().contains(SECRET), "the message shows the secret");
    assertFalse(found.getMessage().contains("Zq8Kx3"), "the message shows part of the secret");
    assertTrue(found.getMessage().contains("smtp-passwort"), "the message names the check");
    assertTrue(found.getMessage().contains("word/document.xml"), "the message names the part");

    AssertionFailedError tooShort =
        assertThrows(
            AssertionFailedError.class,
            () -> OfficeText.assertNoSecrets(Map.of("kurz", "Qx7"), parts, "Paket"));
    assertFalse(tooShort.getMessage().contains("Qx7"), "the length check shows the value");

    OfficeText.assertNoSecrets(Map.of("anderes", "NichtDrin-4711"), parts, "Paket");
  }

  @Test
  void nestedArchivesAreUnpackedToTheGivenDepth() throws IOException {
    byte[] inner = docx("innen");
    byte[] middle = zip(Map.of("Verfahrensdokumentation.docx", inner));
    byte[] outer = zip(Map.of("GoBD.zip", middle));
    Map<String, byte[]> deep = OfficeText.deepEntries(outer, 3, "Paket");
    assertTrue(
        deep.containsKey("GoBD.zip!Verfahrensdokumentation.docx!word/document.xml"),
        "three levels");
    assertFalse(
        OfficeText.deepEntries(outer, 2, "Paket")
            .containsKey("GoBD.zip!Verfahrensdokumentation.docx!word/document.xml"),
        "only two levels");
    assertTrue(OfficeText.isZip(inner), "a DOCX is a ZIP");
    assertTrue(OfficeText.contains(outer, new byte[] {'P', 'K', 5, 6}), "end record");
    assertTrue(OfficeText.endsWithEndRecord(outer), "complete ZIP");
    byte[] cut = java.util.Arrays.copyOf(outer, outer.length - 10);
    assertFalse(OfficeText.endsWithEndRecord(cut), "cut ZIP");
    assertTrue(OfficeText.contains(cut, new byte[] {'P', 'K', 3, 4}), "cut ZIP has entries");
  }
}
