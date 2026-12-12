package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.InvoiceTemplate;
import de.billery.repository.InvoiceTemplateRepository;
import de.billery.template.export.TemplateExporter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exports a template as DOCX or ODT that looks like its PDF and imports again ({@code
 * docs/architecture/document-pipeline.md}, "Template export"). Importing goes through {@code POST
 * /api/documents/import}.
 */
@RestController
public class TemplateExportController {

  private static final MediaType DOCX =
      MediaType.parseMediaType(
          "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  private static final MediaType ODT =
      MediaType.parseMediaType("application/vnd.oasis.opendocument.text");

  /** A block type or a field key, as the block registry names them. */
  private static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9-]{0,30}");

  private final InvoiceTemplateRepository templates;
  private final TemplateExporter exporter;

  /**
   * @param templates the stored templates
   * @param exporter writes the file
   */
  public TemplateExportController(InvoiceTemplateRepository templates, TemplateExporter exporter) {
    this.templates = templates;
    this.exporter = exporter;
  }

  /**
   * Body of {@code POST /api/templates/{id}/export}.
   *
   * @param format {@code docx} or {@code odt}
   * @param textFields per block type, the keys of its editable text fields (the SPA's block
   *     registry knows them); these become bookmarks the import reads back
   */
  public record TemplateExportRequest(String format, Map<String, List<String>> textFields) {}

  /**
   * The template as a file.
   *
   * @param id the template
   * @param request format and editable fields
   * @return the download; 400 for an unknown format or unusable field list, 404 for an unknown
   *     template
   * @throws Exception if the template cannot be laid out or written
   */
  @PostMapping("/api/templates/{id}/export")
  public ResponseEntity<byte[]> export(
      @PathVariable int id, @RequestBody TemplateExportRequest request) throws Exception {
    String format =
        request == null || request.format() == null
            ? ""
            : request.format().toLowerCase(Locale.ROOT).strip();
    if (!"docx".equals(format) && !"odt".equals(format)) {
      throw ApiException.badRequest(ErrorCode.EXCHANGE_FORMAT_UNKNOWN);
    }
    Map<String, List<String>> fields =
        request.textFields() == null ? Map.of() : request.textFields();
    if (fields.size() > 30
        || fields.entrySet().stream()
            .anyMatch(
                e ->
                    !KEY.matcher(e.getKey()).matches()
                        || e.getValue() == null
                        || e.getValue().size() > 30
                        || e.getValue().stream()
                            .anyMatch(k -> k == null || !KEY.matcher(k).matches()))) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    InvoiceTemplate template = templates.findById(id);
    if (template == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_TEMPLATE);
    }
    byte[] file =
        exporter.export(
            template,
            "docx".equals(format) ? TemplateExporter.Format.DOCX : TemplateExporter.Format.ODT,
            fields);
    return ResponseEntity.ok()
        .contentType("docx".equals(format) ? DOCX : ODT)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(
                    DocumentController.fileName(template.getName()) + "." + format,
                    StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(file);
  }
}
