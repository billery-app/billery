package de.billery.template.export;

import de.billery.template.export.ExportModel.Border;
import de.billery.template.export.ExportModel.Cell;
import de.billery.template.export.ExportModel.Image;
import de.billery.template.export.ExportModel.Page;
import de.billery.template.export.ExportModel.ParaStyle;
import de.billery.template.export.ExportModel.RunStyle;
import de.billery.template.export.ExportModel.Table;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * The XML parts of an ODT besides the body: the automatic styles {@link OdtWriter} collects (one
 * per distinct formatting), {@code styles.xml} with the page, {@code meta.xml} with the template
 * data and the manifest.
 */
final class OdtStyles {

  static final String OFFICE = "urn:oasis:names:tc:opendocument:xmlns:office:1.0";
  private static final String STYLE = "urn:oasis:names:tc:opendocument:xmlns:style:1.0";
  private static final String FO = "urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0";
  private static final String META = "urn:oasis:names:tc:opendocument:xmlns:meta:1.0";
  private static final String MANIFEST = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0";
  private static final XMLOutputFactory FACTORY = XMLOutputFactory.newFactory();

  /** Style key (family and properties) → style name; the order is the order of first use. */
  private final Map<String, String> names = new LinkedHashMap<>();

  private final Map<String, String[]> properties = new LinkedHashMap<>();

  /** Writes XML into a byte array. */
  @FunctionalInterface
  interface XmlPart {
    void write(XMLStreamWriter x) throws XMLStreamException;
  }

  static byte[] fragment(XmlPart part) throws XMLStreamException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    XMLStreamWriter x = FACTORY.createXMLStreamWriter(out, "UTF-8");
    part.write(x);
    x.flush();
    return out.toByteArray();
  }

  static String points(double points) {
    return String.format(Locale.ROOT, "%.2fpt", points);
  }

  private static String border(Border border) {
    return border == null ? "none" : points(border.widthPt()) + " solid #" + border.color();
  }

  String paragraph(ParaStyle s) {
    return name(
        "paragraph",
        "paragraph-properties",
        "fo:text-align",
        "justify".equals(s.align()) ? "justify" : alignOf(s.align()),
        "fo:margin-top",
        points(s.spaceBeforePt()),
        "fo:margin-bottom",
        points(s.spaceAfterPt()),
        "fo:background-color",
        s.shading() == null ? "transparent" : "#" + s.shading(),
        "fo:border-top",
        border(s.top()),
        "fo:border-bottom",
        border(s.bottom()),
        "fo:line-height",
        Math.round(s.lineFactor() * 100) + "%");
  }

  String text(RunStyle s) {
    return name(
        "text",
        "text-properties",
        "fo:font-family",
        s.font() == null ? "Arial" : s.font(),
        "fo:font-size",
        points(s.sizePt()),
        "fo:color",
        "#" + s.color(),
        "fo:font-weight",
        s.bold() ? "bold" : "normal",
        "fo:font-style",
        s.italic() ? "italic" : "normal",
        "fo:text-transform",
        s.caps() ? "uppercase" : "none");
  }

  String table(Table t) {
    return name(
        "table", "table-properties", "style:width", points(t.widthPt()), "table:align", t.align());
  }

  String column(double widthPt) {
    return name("table-column", "table-column-properties", "style:column-width", points(widthPt));
  }

  String cell(Cell c) {
    return name(
        "table-cell",
        "table-cell-properties",
        "fo:padding",
        points(c.paddingPt()),
        "fo:background-color",
        c.shading() == null ? "transparent" : "#" + c.shading(),
        "fo:border-top",
        border(c.top()),
        "fo:border-bottom",
        border(c.bottom()),
        "fo:border-left",
        "none",
        "fo:border-right",
        "none",
        "style:vertical-align",
        c.verticalAlign());
  }

  private static String alignOf(String align) {
    return switch (align) {
      case "right" -> "end";
      case "center" -> "center";
      default -> "start";
    };
  }

  /** The name of the style with these properties, created on first use. */
  private String name(String family, String element, String... attributes) {
    String key = family + "|" + element + "|" + String.join("|", attributes);
    return names.computeIfAbsent(
        key,
        k -> {
          String name = family.substring(0, 2).toUpperCase(Locale.ROOT) + (names.size() + 1);
          String[] spec = new String[attributes.length + 2];
          spec[0] = family;
          spec[1] = element;
          System.arraycopy(attributes, 0, spec, 2, attributes.length);
          properties.put(name, spec);
          return name;
        });
  }

  /** {@code content.xml}: the collected automatic styles and the body. */
  byte[] content(byte[] body) throws XMLStreamException {
    byte[] styles =
        fragment(
            x -> {
              for (Map.Entry<String, String[]> e : properties.entrySet()) {
                String[] spec = e.getValue();
                x.writeStartElement("style", "style", STYLE);
                x.writeAttribute("style", STYLE, "name", e.getKey());
                x.writeAttribute("style", STYLE, "family", spec[0]);
                x.writeEmptyElement("style", spec[1], STYLE);
                for (int i = 2; i + 1 < spec.length; i += 2) {
                  attribute(x, spec[i], spec[i + 1]);
                }
                x.writeEndElement();
              }
            });
    String head =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-content"
            + namespaces()
            + " office:version=\"1.3\"><office:automatic-styles>";
    String middle = "</office:automatic-styles><office:body><office:text>";
    String tail = "</office:text></office:body></office:document-content>";
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes(head.getBytes(StandardCharsets.UTF_8));
    out.writeBytes(styles);
    out.writeBytes(middle.getBytes(StandardCharsets.UTF_8));
    out.writeBytes(body);
    out.writeBytes(tail.getBytes(StandardCharsets.UTF_8));
    return out.toByteArray();
  }

  private static void attribute(XMLStreamWriter x, String qualified, String value)
      throws XMLStreamException {
    String prefix = qualified.substring(0, qualified.indexOf(':'));
    String local = qualified.substring(qualified.indexOf(':') + 1);
    String uri =
        switch (prefix) {
          case "fo" -> FO;
          case "table" -> OdtWriter.TABLE;
          default -> STYLE;
        };
    x.writeAttribute(prefix, uri, local, value);
  }

  private static String namespaces() {
    return " xmlns:office=\""
        + OFFICE
        + "\" xmlns:style=\""
        + STYLE
        + "\" xmlns:text=\""
        + OdtWriter.TEXT
        + "\" xmlns:table=\""
        + OdtWriter.TABLE
        + "\" xmlns:draw=\""
        + OdtWriter.DRAW
        + "\" xmlns:fo=\""
        + FO
        + "\" xmlns:xlink=\""
        + OdtWriter.XLINK
        + "\" xmlns:svg=\""
        + OdtWriter.SVG
        + "\" xmlns:meta=\""
        + META
        + "\"";
  }

  /** {@code styles.xml}: paragraphs without default spacing, the page size and margins. */
  static byte[] page(Page p) {
    String xml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-styles"
            + namespaces()
            + " office:version=\"1.3\"><office:styles><style:default-style"
            + " style:family=\"paragraph\"><style:paragraph-properties fo:margin-top=\"0pt\""
            + " fo:margin-bottom=\"0pt\"/></style:default-style></office:styles>"
            + "<office:automatic-styles><style:page-layout style:name=\"pm1\">"
            + "<style:page-layout-properties fo:page-width=\""
            + points(p.widthPt())
            + "\" fo:page-height=\""
            + points(p.heightPt())
            + "\" style:print-orientation=\"portrait\""
            + " fo:margin-top=\""
            + points(p.marginTopPt())
            + "\" fo:margin-bottom=\""
            + points(p.marginBottomPt())
            + "\" fo:margin-left=\""
            + points(p.marginLeftPt())
            + "\" fo:margin-right=\""
            + points(p.marginRightPt())
            + "\"/></style:page-layout>"
            + "</office:automatic-styles><office:master-styles><style:master-page"
            + " style:name=\"Standard\" style:page-layout-name=\"pm1\"/></office:master-styles>"
            + "</office:document-styles>";
    return xml.getBytes(StandardCharsets.UTF_8);
  }

  /** {@code meta.xml} with the template data as user-defined properties. */
  static byte[] metaXml(Map<String, String> properties) throws XMLStreamException {
    return fragment(
        x -> {
          x.writeStartDocument("UTF-8", "1.0");
          x.writeStartElement("office", "document-meta", OFFICE);
          x.writeNamespace("office", OFFICE);
          x.writeNamespace("meta", META);
          x.writeAttribute("office", OFFICE, "version", "1.3");
          x.writeStartElement("office", "meta", OFFICE);
          x.writeStartElement("meta", "generator", META);
          x.writeCharacters("Billery");
          x.writeEndElement();
          for (Map.Entry<String, String> e : properties.entrySet()) {
            x.writeStartElement("meta", "user-defined", META);
            x.writeAttribute("meta", META, "name", e.getKey());
            x.writeAttribute("meta", META, "value-type", "string");
            x.writeCharacters(e.getValue());
            x.writeEndElement();
          }
          x.writeEndElement();
          x.writeEndElement();
          x.writeEndDocument();
        });
  }

  /** {@code META-INF/manifest.xml}. */
  static byte[] manifestXml(List<Image> pictures) throws XMLStreamException {
    return fragment(
        x -> {
          x.writeStartDocument("UTF-8", "1.0");
          x.writeStartElement("manifest", "manifest", MANIFEST);
          x.writeNamespace("manifest", MANIFEST);
          x.writeAttribute("manifest", MANIFEST, "version", "1.3");
          entry(x, "/", "application/vnd.oasis.opendocument.text");
          for (String part : List.of("content.xml", "styles.xml", "meta.xml")) {
            entry(x, part, "text/xml");
          }
          for (int i = 0; i < pictures.size(); i++) {
            Image image = pictures.get(i);
            entry(
                x,
                OdtWriter.picture(i, image),
                "image/" + ("jpg".equals(image.extension()) ? "jpeg" : image.extension()));
          }
          x.writeEndElement();
          x.writeEndDocument();
        });
  }

  private static void entry(XMLStreamWriter x, String path, String type) throws XMLStreamException {
    x.writeEmptyElement("manifest", "file-entry", MANIFEST);
    x.writeAttribute("manifest", MANIFEST, "full-path", path);
    x.writeAttribute("manifest", MANIFEST, "media-type", type);
  }
}
