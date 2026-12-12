package de.billery.template.export;

import java.util.Map;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * The text of the field bookmarks in an ODT's {@code content.xml}. Spaces ({@code text:s}), tabs
 * and line breaks are resolved; a paragraph end inside a field is a line break; the store of
 * tracked changes (deleted text), comments and notes are skipped. A bookmark is identified by its
 * name in ODF.
 */
final class OdtFields {

  private static final String TEXT = OdtWriter.TEXT;
  private static final String OFFICE = OdtStyles.OFFICE;

  private OdtFields() {}

  static Map<String, String> read(XMLStreamReader r) throws XMLStreamException {
    TemplateImport.Fields fields = new TemplateImport.Fields();
    int skip = 0;
    while (r.hasNext()) {
      int event = r.next();
      if (event == XMLStreamConstants.START_ELEMENT) {
        String ns = r.getNamespaceURI();
        String local = r.getLocalName();
        if (skipped(ns, local)) {
          skip++;
        } else if (skip == 0 && TEXT.equals(ns)) {
          switch (local) {
            case "bookmark-start" -> {
              String name = r.getAttributeValue(TEXT, "name");
              fields.open(name, name);
            }
            case "bookmark-end" -> fields.close(r.getAttributeValue(TEXT, "name"));
            case "s" -> {
              String count = r.getAttributeValue(TEXT, "c");
              int n;
              try {
                n = count == null ? 1 : Math.max(1, Math.min(100, Integer.parseInt(count)));
              } catch (NumberFormatException e) {
                n = 1;
              }
              fields.append(" ".repeat(n));
            }
            case "tab" -> fields.append("\t");
            case "line-break" -> fields.append("\n");
            default -> {
              // spans, paragraphs and the like carry their text as characters
            }
          }
        }
      } else if (event == XMLStreamConstants.END_ELEMENT) {
        String ns = r.getNamespaceURI();
        String local = r.getLocalName();
        if (skipped(ns, local)) {
          skip--;
        } else if (skip == 0 && TEXT.equals(ns) && ("p".equals(local) || "h".equals(local))) {
          fields.append("\n");
        }
      } else if (skip == 0
          && (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)) {
        fields.append(r.getText());
      }
    }
    return fields.result();
  }

  private static boolean skipped(String ns, String local) {
    return TEXT.equals(ns) && ("tracked-changes".equals(local) || "note".equals(local))
        || OFFICE.equals(ns) && "annotation".equals(local);
  }
}
