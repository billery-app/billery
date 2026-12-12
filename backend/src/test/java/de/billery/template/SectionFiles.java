package de.billery.template;

import de.billery.template.DocumentConversionService.DocumentSection;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.docx4j.openpackaging.packages.WordprocessingMLPackage;
import org.docx4j.openpackaging.parts.WordprocessingML.MainDocumentPart;
import org.odftoolkit.odfdom.doc.OdfTextDocument;
import org.odftoolkit.odfdom.dom.element.office.OfficeTextElement;
import org.w3c.dom.Node;

/**
 * Writes ordinary letters for the import tests: every heading in Word's style "Heading 1" or as ODF
 * {@code text:h}, every paragraph plain. The app exports templates differently since the visual
 * export (template.export); a file like these is what someone brings from Word.
 */
public final class SectionFiles {

  private SectionFiles() {}

  /**
   * @param sections headings and paragraphs
   * @return a DOCX
   * @throws Exception if docx4j fails
   */
  public static byte[] docx(List<DocumentSection> sections) throws Exception {
    WordprocessingMLPackage wordPackage = WordprocessingMLPackage.createPackage();
    MainDocumentPart documentPart = wordPackage.getMainDocumentPart();
    for (DocumentSection section : sections) {
      if (section.heading() != null && !section.heading().isBlank()) {
        documentPart.addStyledParagraphOfText("Heading1", oneLine(section.heading()));
      }
      for (String paragraph : section.paragraphs()) {
        documentPart.addParagraphOfText(oneLine(paragraph));
      }
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    wordPackage.save(out);
    return out.toByteArray();
  }

  /**
   * @param sections headings and paragraphs
   * @return an ODT
   * @throws Exception if odfdom fails
   */
  public static byte[] odt(List<DocumentSection> sections) throws Exception {
    try (OdfTextDocument odt = OdfTextDocument.newTextDocument()) {
      OfficeTextElement root = odt.getContentRoot();
      List<Node> empty = new ArrayList<>();
      for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
        if ("p".equals(child.getLocalName()) && child.getTextContent().isBlank()) {
          empty.add(child);
        }
      }
      empty.forEach(root::removeChild);
      for (DocumentSection section : sections) {
        if (section.heading() != null && !section.heading().isBlank()) {
          root.newTextHElement(1).setTextContent(oneLine(section.heading()));
        }
        for (String paragraph : section.paragraphs()) {
          odt.newParagraph(oneLine(paragraph));
        }
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      odt.save(out);
      return out.toByteArray();
    }
  }

  private static String oneLine(String text) {
    return text.replaceAll("\\s*[\\r\\n]+\\s*", " ").strip();
  }
}
