package de.billery.template.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.data.InvoiceTemplate;
import de.billery.pdf.TemplateExportRenderer;
import de.billery.storage.FileStorage;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Exports a template as a DOCX or ODT that looks like its PDF and imports again: the template is
 * laid out like the PDF preview with its fields marked and its variables masked ({@link
 * ExportMarkers}), read into an {@link ExportModel} ({@link LayoutReader}) and written by {@link
 * DocxWriter} or {@link OdtWriter}; the template data travels along as custom properties ({@link
 * TemplateProperties}).
 */
@Service
public class TemplateExporter {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final TemplateExportRenderer renderer;
  private final FileStorage files;

  /**
   * @param renderer lays the template out like its PDF preview
   * @param files the upload storage, for the logo
   */
  public TemplateExporter(TemplateExportRenderer renderer, FileStorage files) {
    this.renderer = renderer;
    this.files = files;
  }

  /** The formats of the export. */
  public enum Format {
    DOCX,
    ODT
  }

  /**
   * Exports a template.
   *
   * @param template the stored template
   * @param format the file format
   * @param textFields per block type, the keys of its editable text fields
   * @return the file
   * @throws Exception if the template cannot be laid out or written
   */
  public byte[] export(
      InvoiceTemplate template, Format format, Map<String, List<String>> textFields)
      throws Exception {
    InvoiceTemplate marked = ExportMarkers.marked(template, textFields);
    TemplateExportRenderer.Layout layout = renderer.layout(marked);
    ExportModel.Doc doc = LayoutReader.read(layout.renderer(), files::read);
    Map<String, String> properties = TemplateProperties.write(stored(template));
    return format == Format.DOCX
        ? DocxWriter.write(doc, properties)
        : OdtWriter.write(doc, properties);
  }

  /**
   * Exports a rendered document (an invoice, offer, dunning letter …) as it looks in its PDF: no
   * bookmarks and no template data, an editable copy. For an issued document the PDF and the
   * e-invoice stay the record; the copy is not one.
   *
   * @param html the XHTML the document's PDF shows
   * @param format the file format
   * @return the file
   * @throws Exception if the document cannot be laid out or written
   */
  public byte[] exportDocument(String html, Format format) throws Exception {
    TemplateExportRenderer.Layout layout = renderer.layout(html);
    ExportModel.Doc doc = LayoutReader.read(layout.renderer(), files::read);
    return format == Format.DOCX ? DocxWriter.write(doc, Map.of()) : OdtWriter.write(doc, Map.of());
  }

  /** The template data the file carries: the blocks in page order, as the import numbers them. */
  private static TemplateProperties.Stored stored(InvoiceTemplate template)
      throws JsonProcessingException {
    return new TemplateProperties.Stored(
        template.getDocumentTypeId(),
        new int[] {
          template.getMarginTopMm(),
          template.getMarginRightMm(),
          template.getMarginBottomMm(),
          template.getMarginLeftMm()
        },
        template.getCssContent(),
        JSON.writeValueAsString(ExportMarkers.inPageOrder(template.getBlocks())));
  }
}
