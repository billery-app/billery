package de.billery.api.controller;

import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.template.DocumentConversionService;
import de.billery.template.DocumentConversionService.ExchangeDocument;
import de.billery.template.EmptyDocumentException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Template exchange with word processors: a template as DOCX or ODT and back.
 *
 * <p>The file format is a list of sections (a heading per block, below it lines like "Text: …" with
 * the template's {@code {{variables}}}). Which block and field a line belongs to is decided by the
 * SPA ({@code utils/documents/documentExchange.ts}), which knows the block fields; this controller
 * only converts. Importing saves nothing: the SPA opens the result in the template editor, and the
 * template is saved like any other.
 */
@RestController
@RequestMapping("/api/documents")
public class DocumentController {

  private static final Logger LOGGER = Logger.getLogger(DocumentController.class.getName());

  private final DocumentConversionService conversionService;

  /**
   * @param conversionService reads and writes DOCX / ODT
   */
  public DocumentController(DocumentConversionService conversionService) {
    this.conversionService = conversionService;
  }

  /**
   * Reads a DOCX or ODT into sections. Nothing is stored.
   *
   * @param file the upload ({@code .docx} or {@code .odt})
   * @return the file name and the sections; 400 with a German message for an empty, unreadable or
   *     refused file
   */
  @PostMapping("/import")
  public ResponseEntity<?> importDocument(@RequestParam("file") MultipartFile file) {
    try {
      ExchangeDocument document = conversionService.importDocument(file);
      return ResponseEntity.ok(document);
    } catch (EmptyDocumentException e) {
      return ResponseEntity.badRequest().body(ErrorBody.from(e));
    } catch (IllegalArgumentException e) {
      LOGGER.log(Level.WARNING, "Document import refused", e);
      return ResponseEntity.badRequest()
          .body(ErrorBody.from(ErrorCode.EXCHANGE_IMPORT_UNREADABLE.with()));
    }
  }

  /**
   * A file name from a template name: path separators, control characters and quotes removed, at
   * most 100 characters, "Vorlage" when nothing is left.
   */
  static String fileName(String name) {
    String clean = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").strip();
    clean = clean.replaceAll("\\s+", " ");
    if (clean.length() > 100) {
      clean = clean.substring(0, 100).strip();
    }
    return clean.isEmpty() ? "Vorlage" : clean;
  }
}
