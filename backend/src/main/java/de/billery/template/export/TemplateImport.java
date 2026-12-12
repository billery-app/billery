package de.billery.template.export;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.xmlbeans.XmlCursor;
import org.openxmlformats.schemas.officeDocument.x2006.customProperties.CTProperty;

/**
 * Reads a file of the template export back: the template data from its custom properties ({@link
 * TemplateProperties}) and the edited text of every field from its bookmark. A file without the
 * properties is no template export (an ordinary letter); the caller then reads it as sections.
 * Deleted text of tracked changes and comments are left out; a paragraph break inside a field is a
 * line break of the field.
 *
 * <p>The archive is checked before (size, entries, no DOCTYPE, nesting: {@code
 * DocumentConversionService}).
 */
public final class TemplateImport {

  private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
  private static final String META = "urn:oasis:names:tc:opendocument:xmlns:meta:1.0";
  private static final int MAX_FIELD = 10_000;

  private TemplateImport() {}

  /**
   * A template read from a file.
   *
   * @param stored the template data
   * @param fields field ({@code "3.companyName"}) → its text as edited
   */
  public record TemplateFile(TemplateProperties.Stored stored, Map<String, String> fields) {}

  /**
   * Reads a file.
   *
   * @param archive the DOCX or ODT
   * @param extension {@code docx} or {@code odt}
   * @return the template, or null if the file is no template export
   * @throws Exception if the file cannot be read
   */
  public static TemplateFile read(byte[] archive, String extension) throws Exception {
    return "docx".equals(extension) ? docx(archive) : odt(archive);
  }

  private static TemplateFile docx(byte[] archive) throws IOException {
    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(archive))) {
      Map<String, String> properties = new HashMap<>();
      for (CTProperty p :
          doc.getProperties().getCustomProperties().getUnderlyingProperties().getPropertyList()) {
        if (p.isSetLpwstr()) {
          properties.put(p.getName(), p.getLpwstr());
        }
      }
      TemplateProperties.Stored stored = TemplateProperties.read(properties);
      if (stored == null) {
        return null;
      }
      Fields fields = new Fields();
      try (XmlCursor c = doc.getDocument().getBody().newCursor()) {
        int skip = 0;
        while (c.hasNextToken()) {
          XmlCursor.TokenType token = c.toNextToken();
          if (token.isStart() && W.equals(c.getName().getNamespaceURI())) {
            String local = c.getName().getLocalPart();
            switch (local) {
              case "del", "moveFrom" -> {
                skip++;
              }
              case "bookmarkStart" -> fields.open(attr(c, "id"), attr(c, "name"));
              case "bookmarkEnd" -> fields.close(attr(c, "id"));
              case "t" -> {
                if (skip == 0) {
                  fields.append(c.getTextValue());
                }
              }
              case "br", "cr" -> fields.append("\n");
              case "tab" -> fields.append("\t");
              default -> {
                // other elements carry no text of their own
              }
            }
          } else if (token.isEnd()
              && W.equals(c.getName() == null ? null : c.getName().getNamespaceURI())) {
            String local = c.getName().getLocalPart();
            if ("del".equals(local) || "moveFrom".equals(local)) {
              skip--;
            } else if ("p".equals(local)) {
              fields.append("\n");
            }
          }
        }
      }
      return new TemplateFile(stored, fields.result());
    }
  }

  private static String attr(XmlCursor c, String name) {
    String value = c.getAttributeText(new javax.xml.namespace.QName(W, name));
    return value == null ? "" : value;
  }

  private static TemplateFile odt(byte[] archive) throws IOException, XMLStreamException {
    Optional<byte[]> metaPart = part(archive, "meta.xml");
    Optional<byte[]> contentPart = part(archive, "content.xml");
    if (metaPart.isEmpty() || contentPart.isEmpty()) {
      return null;
    }
    byte[] meta = metaPart.get();
    byte[] content = contentPart.get();
    Map<String, String> properties = new HashMap<>();
    XMLStreamReader r = reader(meta);
    while (r.hasNext()) {
      if (r.next() == XMLStreamConstants.START_ELEMENT
          && "user-defined".equals(r.getLocalName())
          && META.equals(r.getNamespaceURI())) {
        String name = r.getAttributeValue(META, "name");
        properties.put(name, r.getElementText());
      }
    }
    TemplateProperties.Stored stored = TemplateProperties.read(properties);
    return stored == null ? null : new TemplateFile(stored, OdtFields.read(reader(content)));
  }

  static XMLStreamReader reader(byte[] xml) throws XMLStreamException {
    XMLInputFactory factory = XMLInputFactory.newFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    return factory.createXMLStreamReader(new ByteArrayInputStream(xml));
  }

  private static Optional<byte[]> part(byte[] archive, String name) throws IOException {
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        if (name.equals(e.getName())) {
          return Optional.of(readAll(zip));
        }
      }
    }
    return Optional.empty();
  }

  private static byte[] readAll(InputStream in) throws IOException {
    return in.readAllBytes();
  }

  /** The text of open bookmarks while a document is read in order. */
  static final class Fields {
    private final Map<String, String> openById = new HashMap<>();
    private final Map<String, StringBuilder> text = new LinkedHashMap<>();

    void open(String id, String name) {
      String field = ExportMarkers.fieldOf(name);
      if (field != null && !text.containsKey(field)) {
        openById.put(id, field);
        text.put(field, new StringBuilder());
      }
    }

    void close(String id) {
      openById.remove(id);
    }

    void append(String value) {
      for (String field : openById.values()) {
        StringBuilder sb = text.get(field);
        if (sb.length() < MAX_FIELD) {
          sb.append(value);
        }
      }
    }

    Map<String, String> result() {
      Map<String, String> out = new LinkedHashMap<>();
      text.forEach(
          (field, sb) -> {
            String value = sb.toString().replaceAll("\\n+$", "");
            out.put(field, value.length() > MAX_FIELD ? value.substring(0, MAX_FIELD) : value);
          });
      return out;
    }
  }
}
