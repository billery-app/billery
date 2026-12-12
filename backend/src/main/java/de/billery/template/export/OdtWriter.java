package de.billery.template.export;

import de.billery.template.export.ExportModel.BodyItem;
import de.billery.template.export.ExportModel.Cell;
import de.billery.template.export.ExportModel.Doc;
import de.billery.template.export.ExportModel.Image;
import de.billery.template.export.ExportModel.Inline;
import de.billery.template.export.ExportModel.Para;
import de.billery.template.export.ExportModel.Table;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * Writes an {@link ExportModel} as ODT (OpenDocument text, written directly as XML): automatic
 * paragraph, text, table and cell styles ({@link OdtStyles}), the logo as a picture, every editable
 * field as a bookmark, and the template data as user-defined properties in {@code meta.xml}.
 */
final class OdtWriter {

  static final String TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0";
  static final String TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0";
  static final String DRAW = "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0";
  static final String SVG = "urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0";
  static final String XLINK = "http://www.w3.org/1999/xlink";

  private final OdtStyles styles = new OdtStyles();
  private final List<Image> pictures = new ArrayList<>();

  private OdtWriter() {}

  /**
   * Writes the document.
   *
   * @param model the content
   * @param properties name → value, stored as user-defined properties
   * @return the ODT bytes
   * @throws IOException if writing fails
   */
  static byte[] write(Doc model, Map<String, String> properties) throws IOException {
    OdtWriter writer = new OdtWriter();
    try {
      byte[] body = writer.body(model);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      try (ZipOutputStream zip = new ZipOutputStream(out)) {
        // the mimetype comes first and uncompressed, so tools recognise the file by its start
        byte[] mime = "application/vnd.oasis.opendocument.text".getBytes(StandardCharsets.US_ASCII);
        ZipEntry entry = new ZipEntry("mimetype");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(mime.length);
        CRC32 crc = new CRC32();
        crc.update(mime);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(mime);
        zip.closeEntry();
        put(zip, "content.xml", writer.styles.content(body));
        put(zip, "styles.xml", OdtStyles.page(model.page()));
        put(zip, "meta.xml", OdtStyles.metaXml(properties));
        for (int i = 0; i < writer.pictures.size(); i++) {
          put(zip, picture(i, writer.pictures.get(i)), writer.pictures.get(i).data());
        }
        put(zip, "META-INF/manifest.xml", OdtStyles.manifestXml(writer.pictures));
      }
      return out.toByteArray();
    } catch (XMLStreamException e) {
      throw new IOException("ODT could not be written", e);
    }
  }

  static String picture(int index, Image image) {
    return "Pictures/logo" + index + "." + image.extension();
  }

  private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(data);
    zip.closeEntry();
  }

  /** The body of {@code content.xml}; the styles it uses are collected on the way. */
  private byte[] body(Doc model) throws XMLStreamException {
    return OdtStyles.fragment(
        x -> {
          for (BodyItem item : model.body()) {
            item(x, item);
          }
        });
  }

  private void item(XMLStreamWriter x, BodyItem item) throws XMLStreamException {
    if (item instanceof Para para) {
      paragraph(x, para);
    } else if (item instanceof Table table) {
      writeTable(x, table);
    }
  }

  private void paragraph(XMLStreamWriter x, Para para) throws XMLStreamException {
    x.writeStartElement("text", "p", TEXT);
    x.writeAttribute("text", TEXT, "style-name", styles.paragraph(para.style()));
    for (Inline inline : para.inlines()) {
      switch (inline) {
        case ExportModel.Text t -> {
          x.writeStartElement("text", "span", TEXT);
          x.writeAttribute("text", TEXT, "style-name", styles.text(t.style()));
          spaces(x, t.text());
          x.writeEndElement();
        }
        case ExportModel.Break b -> x.writeEmptyElement("text", "line-break", TEXT);
        case Image image -> image(x, image);
        case ExportModel.MarkStart s -> {
          x.writeEmptyElement("text", "bookmark-start", TEXT);
          x.writeAttribute("text", TEXT, "name", s.name());
        }
        case ExportModel.MarkEnd e -> {
          x.writeEmptyElement("text", "bookmark-end", TEXT);
          x.writeAttribute("text", TEXT, "name", e.name());
        }
      }
    }
    x.writeEndElement();
  }

  /** Text with a leading space or double spaces needs {@code text:s}; ODF collapses them. */
  private static void spaces(XMLStreamWriter x, String text) throws XMLStreamException {
    StringBuilder run = new StringBuilder();
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      boolean collapsed = c == ' ' && (i == 0 || text.charAt(i - 1) == ' ');
      if (collapsed) {
        x.writeCharacters(run.toString());
        run.setLength(0);
        x.writeEmptyElement("text", "s", TEXT);
      } else {
        run.append(c);
      }
    }
    x.writeCharacters(run.toString());
  }

  private void image(XMLStreamWriter x, Image image) throws XMLStreamException {
    String href = picture(pictures.size(), image);
    pictures.add(image);
    x.writeStartElement("draw", "frame", DRAW);
    x.writeAttribute("text", TEXT, "anchor-type", "as-char");
    x.writeAttribute("svg", SVG, "width", OdtStyles.points(image.widthPt()));
    x.writeAttribute("svg", SVG, "height", OdtStyles.points(image.heightPt()));
    x.writeEmptyElement("draw", "image", DRAW);
    x.writeAttribute("xlink", XLINK, "href", href);
    x.writeAttribute("xlink", XLINK, "type", "simple");
    x.writeAttribute("xlink", XLINK, "show", "embed");
    x.writeAttribute("xlink", XLINK, "actuate", "onLoad");
    x.writeEndElement();
  }

  private void writeTable(XMLStreamWriter x, Table table) throws XMLStreamException {
    int columns = table.rows().stream().mapToInt(List::size).max().orElse(1);
    List<Cell> widest =
        table.rows().stream().filter(r -> r.size() == columns).findFirst().orElse(List.of());
    x.writeStartElement("table", "table", TABLE);
    x.writeAttribute("table", TABLE, "style-name", styles.table(table));
    for (int c = 0; c < columns; c++) {
      double width = c < widest.size() ? widest.get(c).widthPt() : table.widthPt() / columns;
      x.writeEmptyElement("table", "table-column", TABLE);
      x.writeAttribute("table", TABLE, "style-name", styles.column(width));
    }
    for (List<Cell> row : table.rows()) {
      x.writeStartElement("table", "table-row", TABLE);
      for (int c = 0; c < columns; c++) {
        x.writeStartElement("table", "table-cell", TABLE);
        if (c < row.size()) {
          Cell cell = row.get(c);
          x.writeAttribute("table", TABLE, "style-name", styles.cell(cell));
          x.writeAttribute("office", OdtStyles.OFFICE, "value-type", "string");
          for (BodyItem item : cell.content()) {
            item(x, item);
          }
        } else {
          x.writeEmptyElement("text", "p", TEXT);
        }
        x.writeEndElement();
      }
      x.writeEndElement();
    }
    x.writeEndElement();
  }
}
