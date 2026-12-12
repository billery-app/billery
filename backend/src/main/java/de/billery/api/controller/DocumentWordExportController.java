package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.document.DocumentFileNames;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.DocumentPdfService;
import de.billery.repository.InvoiceRepository;
import de.billery.template.export.TemplateExporter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A document (invoice, offer, credit note, dunning letter …) as DOCX or ODT, laid out like its PDF
 * ({@code docs/architecture/document-pipeline.md}, "Template export"). The file is an editable
 * copy: for an issued document the PDF and the e-invoice stay the record, unchanged.
 */
@RestController
public class DocumentWordExportController {

  private static final MediaType DOCX =
      MediaType.parseMediaType(
          "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  private static final MediaType ODT =
      MediaType.parseMediaType("application/vnd.oasis.opendocument.text");

  private final InvoiceRepository invoices;
  private final DocumentPdfService pdfs;
  private final DocumentFileNames fileNames;
  private final TemplateExporter exporter;

  /**
   * @param invoices the documents
   * @param pdfs gives the XHTML the document's PDF shows (snapshot or current state)
   * @param fileNames the name of the download, as for the PDF
   * @param exporter lays the XHTML out and writes the file
   */
  public DocumentWordExportController(
      InvoiceRepository invoices,
      DocumentPdfService pdfs,
      DocumentFileNames fileNames,
      TemplateExporter exporter) {
    this.invoices = invoices;
    this.pdfs = pdfs;
    this.fileNames = fileNames;
    this.exporter = exporter;
  }

  /**
   * The document as a word-processor file.
   *
   * @param id the document
   * @param format {@code docx} or {@code odt}
   * @return the download; 400 for another format, 404 for an unknown document
   * @throws Exception if the document cannot be rendered or written
   */
  @GetMapping("/api/invoices/{id}/export")
  public ResponseEntity<byte[]> export(@PathVariable int id, @RequestParam String format)
      throws Exception {
    String f = format == null ? "" : format.toLowerCase(Locale.ROOT).strip();
    if (!"docx".equals(f) && !"odt".equals(f)) {
      throw ApiException.badRequest(ErrorCode.EXCHANGE_FORMAT_UNKNOWN);
    }
    Invoice invoice = invoices.findById(id);
    if (invoice == null) {
      throw new DocumentNotFoundException(id);
    }
    byte[] file =
        exporter.exportDocument(
            pdfs.visibleHtml(invoice),
            "docx".equals(f) ? TemplateExporter.Format.DOCX : TemplateExporter.Format.ODT);
    return ResponseEntity.ok()
        .contentType("docx".equals(f) ? DOCX : ODT)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(fileNames.withExtension(invoice, f), StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(file);
  }
}
