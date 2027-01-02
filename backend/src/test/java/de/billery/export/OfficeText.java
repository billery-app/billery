package de.billery.export;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Test helpers for the generated office documents of #75 (Verfahrensdokumentation as DOCX or ODT)
 * and the ZIPs around them.
 *
 * <p>Rules every helper keeps (the documents carry company data): no message of a failed check ever
 * contains document content, a paragraph, a stored value or a secret; it names only a check id, the
 * format, the archive part and at most an index or a count. Paragraph lists are compared only
 * through {@link #assertSameParagraphs}.
 *
 * <p>The parsers are strict, there is no auto-detection: {@link #docxParagraphs} reads only {@code
 * word/document.xml} of a DOCX and refuses an ODT, {@link #odtParagraphs} reads only {@code
 * content.xml} of an ODT and refuses a DOCX.
 */
public final class OfficeText {

  /** Namespace of WordprocessingML. */
  static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

  /** Namespace of the ODF text elements. */
  static final String TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0";

  /** The MIME type an ODT names in its {@code mimetype} entry. */
  static final String ODT_MIME = "application/vnd.oasis.opendocument.text";

  /** Shortest secret a named check accepts: short values match by chance. */
  public static final int MIN_SECRET_LENGTH = 6;

  private static final Pattern SPACES = Pattern.compile("\\s+");

  private OfficeText() {}

  /**
   * All entries of a ZIP, in order (not nested ZIPs).
   *
   * @param zip the archive
   * @param label names the archive in a failure
   * @return entry name to bytes
   */
  public static Map<String, byte[]> entries(byte[] zip, String label) {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        entries.put(entry.getName(), in.readAllBytes());
      }
    } catch (IOException e) {
      fail(label + ": kein lesbares ZIP");
    }
    assertTrue(!entries.isEmpty(), label + ": ZIP ohne Einträge");
    return entries;
  }

  /**
   * Whether the bytes start like a ZIP ({@code PK\3\4}).
   *
   * @param bytes the bytes
   * @return true for a ZIP
   */
  public static boolean isZip(byte[] bytes) {
    return bytes != null
        && bytes.length > 4
        && bytes[0] == 'P'
        && bytes[1] == 'K'
        && bytes[2] == 3
        && bytes[3] == 4;
  }

  /**
   * All entries of a ZIP and of the ZIPs (also DOCX / ODT) inside it, up to {@code depth} levels;
   * nested names are joined with {@code !}.
   *
   * @param zip the archive
   * @param depth how many levels to unpack (1: only this ZIP)
   * @param label names the archive in a failure
   * @return entry path to bytes
   */
  public static Map<String, byte[]> deepEntries(byte[] zip, int depth, String label) {
    Map<String, byte[]> all = new LinkedHashMap<>();
    for (Map.Entry<String, byte[]> entry : entries(zip, label).entrySet()) {
      all.put(entry.getKey(), entry.getValue());
      if (depth > 1 && isZip(entry.getValue())) {
        deepEntries(entry.getValue(), depth - 1, label + "!" + entry.getKey())
            .forEach((name, bytes) -> all.put(entry.getKey() + "!" + name, bytes));
      }
    }
    return all;
  }

  /**
   * The paragraphs of a DOCX ({@code word/document.xml}, every {@code w:p}), whitespace collapsed,
   * empty paragraphs left out. Refuses anything that is not a DOCX, an ODT in particular.
   *
   * @param docx the document
   * @return the paragraphs in document order
   */
  public static List<String> docxParagraphs(byte[] docx) {
    Map<String, byte[]> parts = entries(docx, "DOCX");
    assertTrue(
        !parts.containsKey("content.xml"), "DOCX erwartet, ODT-Inhalt (content.xml) gefunden");
    assertTrue(!parts.containsKey("mimetype"), "DOCX erwartet, ODT-mimetype gefunden");
    assertTrue(parts.containsKey("word/document.xml"), "DOCX ohne word/document.xml");
    assertTrue(parts.containsKey("[Content_Types].xml"), "DOCX ohne [Content_Types].xml");
    Document xml = parse(parts.get("word/document.xml"), "DOCX word/document.xml");
    List<String> paragraphs = new ArrayList<>();
    NodeList ps = xml.getElementsByTagNameNS(W, "p");
    for (int i = 0; i < ps.getLength(); i++) {
      StringBuilder text = new StringBuilder();
      docxText(ps.item(i), text);
      add(paragraphs, text);
    }
    return paragraphs;
  }

  /**
   * The paragraphs and headings of an ODT ({@code content.xml}, every {@code text:p} and {@code
   * text:h}), whitespace collapsed, empty ones left out. Refuses anything that is not an ODT, a
   * DOCX in particular.
   *
   * @param odt the document
   * @return the paragraphs in document order
   */
  public static List<String> odtParagraphs(byte[] odt) {
    Map<String, byte[]> parts = entries(odt, "ODT");
    assertTrue(!parts.containsKey("word/document.xml"), "ODT erwartet, DOCX-Inhalt gefunden");
    assertTrue(parts.containsKey("content.xml"), "ODT ohne content.xml");
    assertTrue(parts.containsKey("mimetype"), "ODT ohne mimetype");
    assertTrue(
        ODT_MIME.equals(new String(parts.get("mimetype"), StandardCharsets.US_ASCII).trim()),
        "ODT mit falschem mimetype");
    Document xml = parse(parts.get("content.xml"), "ODT content.xml");
    List<String> paragraphs = new ArrayList<>();
    collectOdt(xml.getDocumentElement(), paragraphs);
    return paragraphs;
  }

  /**
   * The paragraphs of a document in the given format.
   *
   * @param format {@code docx} or {@code odt}
   * @param bytes the document
   * @return its paragraphs
   */
  public static List<String> paragraphs(String format, byte[] bytes) {
    return switch (format) {
      case "docx" -> docxParagraphs(bytes);
      case "odt" -> odtParagraphs(bytes);
      default -> fail("unbekanntes Format im Test");
    };
  }

  /**
   * The only comparison of paragraph lists: the message names the check and at most the first
   * differing index and the counts, never a paragraph.
   *
   * @param expected the reference
   * @param actual the paragraphs to check
   * @param label names the check
   */
  public static void assertSameParagraphs(
      List<String> expected, List<String> actual, String label) {
    int first = -1;
    int common = Math.min(expected.size(), actual.size());
    for (int i = 0; i < common && first < 0; i++) {
      if (!expected.get(i).equals(actual.get(i))) {
        first = i;
      }
    }
    assertTrue(
        expected.equals(actual),
        label
            + ": Absätze weichen ab (erste Abweichung bei Index "
            + (first < 0 ? common : first)
            + ", erwartet "
            + expected.size()
            + " Absätze, erhalten "
            + actual.size()
            + ")");
  }

  /**
   * Whether one paragraph matches.
   *
   * @param paragraphs the paragraphs
   * @param pattern what one paragraph must contain
   * @return true if any paragraph matches
   */
  public static boolean anyMatches(List<String> paragraphs, Pattern pattern) {
    return paragraphs.stream().anyMatch(p -> pattern.matcher(p).find());
  }

  /**
   * Fails unless one paragraph matches every pattern.
   *
   * @param paragraphs the paragraphs
   * @param label names the check (and the format) in the failure
   * @param patterns what the one paragraph must contain
   */
  public static void assertParagraph(List<String> paragraphs, String label, Pattern... patterns) {
    assertTrue(indexOf(paragraphs, patterns) >= 0, label + ": kein passender Absatz");
  }

  /**
   * The first paragraph that matches every pattern.
   *
   * @param paragraphs the paragraphs
   * @param patterns what the paragraph must contain
   * @return its index, or -1
   */
  public static int indexOf(List<String> paragraphs, Pattern... patterns) {
    for (int i = 0; i < paragraphs.size(); i++) {
      boolean all = true;
      for (Pattern pattern : patterns) {
        all &= pattern.matcher(paragraphs.get(i)).find();
      }
      if (all) {
        return i;
      }
    }
    return -1;
  }

  /**
   * Fails if a secret is in any part. Each secret is a named check (id to value); a failure names
   * the id and the archive part, never the value, also not for a value too short to check.
   *
   * @param secrets check id to secret value
   * @param parts archive part to bytes (e.g. from {@link #deepEntries})
   * @param label names the archive
   */
  public static void assertNoSecrets(
      Map<String, String> secrets, Map<String, byte[]> parts, String label) {
    for (Map.Entry<String, String> secret : secrets.entrySet()) {
      String value = secret.getValue();
      assertTrue(
          value != null && value.length() >= MIN_SECRET_LENGTH,
          "Prüffall " + secret.getKey() + " ist zu kurz für eine Geheimnisprüfung");
      for (Map.Entry<String, byte[]> part : parts.entrySet()) {
        boolean found =
            new String(part.getValue(), StandardCharsets.UTF_8).contains(value)
                || new String(part.getValue(), StandardCharsets.ISO_8859_1).contains(value)
                || new String(part.getValue(), StandardCharsets.UTF_8).contains(xmlEscaped(value));
        assertTrue(
            !found,
            "Geheimnis aus Prüffall " + secret.getKey() + " in " + label + "/" + part.getKey());
      }
    }
  }

  /**
   * Whether the bytes contain a byte sequence.
   *
   * @param bytes where to look
   * @param needle what to find
   * @return true if found
   */
  public static boolean contains(byte[] bytes, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= bytes.length; i++) {
      for (int j = 0; j < needle.length; j++) {
        if (bytes[i + j] != needle[j]) {
          continue outer;
        }
      }
      return true;
    }
    return false;
  }

  /**
   * Whether the bytes end with a ZIP's end-of-central-directory record ({@code PK\\5\\6} plus its
   * comment): a streamed ZIP that broke off has none. Records of ZIPs stored inside do not count.
   *
   * @param bytes the received bytes
   * @return true for a complete ZIP
   */
  public static boolean endsWithEndRecord(byte[] bytes) {
    for (int i = bytes.length - 22; i >= 0 && i >= bytes.length - 22 - 0xffff; i--) {
      if (bytes[i] == 'P' && bytes[i + 1] == 'K' && bytes[i + 2] == 5 && bytes[i + 3] == 6) {
        int comment = (bytes[i + 20] & 0xff) | (bytes[i + 21] & 0xff) << 8;
        if (i + 22 + comment == bytes.length) {
          return true;
        }
      }
    }
    return false;
  }

  // ---- parsing ---------------------------------------------------------------------------------

  private static String xmlEscaped(String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;");
  }

  private static Document parse(byte[] xml, String label) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
    } catch (Exception e) {
      return fail(label + ": kein gültiges XML");
    }
  }

  private static void docxText(Node node, StringBuilder text) {
    for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child instanceof Element element && W.equals(element.getNamespaceURI())) {
        switch (element.getLocalName()) {
          case "t" -> text.append(element.getTextContent());
          case "tab", "br", "cr" -> text.append(' ');
          case "p" -> {
            // a nested paragraph (text box) is a paragraph of its own
          }
          default -> docxText(element, text);
        }
      } else if (child instanceof Element element) {
        docxText(element, text);
      }
    }
  }

  private static void collectOdt(Element element, List<String> paragraphs) {
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (!(child instanceof Element e)) {
        continue;
      }
      boolean paragraph =
          TEXT.equals(e.getNamespaceURI())
              && ("p".equals(e.getLocalName()) || "h".equals(e.getLocalName()));
      if (paragraph) {
        StringBuilder text = new StringBuilder();
        odtText(e, text);
        add(paragraphs, text);
      } else {
        collectOdt(e, paragraphs);
      }
    }
  }

  private static void odtText(Node node, StringBuilder text) {
    for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
        text.append(child.getNodeValue());
      } else if (child instanceof Element e && TEXT.equals(e.getNamespaceURI())) {
        switch (e.getLocalName()) {
          case "s", "tab", "line-break" -> text.append(' ');
          case "note", "p", "h" -> {
            // notes and nested paragraphs are not part of this paragraph's text
          }
          default -> odtText(e, text);
        }
      } else if (child instanceof Element e) {
        odtText(e, text);
      }
    }
  }

  private static void add(List<String> paragraphs, StringBuilder text) {
    String normalized =
        SPACES.matcher(text.toString().replace('\u00a0', ' ')).replaceAll(" ").trim();
    if (!normalized.isEmpty()) {
      paragraphs.add(normalized);
    }
  }
}
