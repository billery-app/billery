package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.storage.FileSecurityService;
import de.billery.template.DocumentConversionService;
import de.billery.template.DocumentConversionService.DocumentSection;
import de.billery.template.DocumentConversionService.ExchangeDocument;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

/** The import endpoint: a letter as sections, nothing stored; the file name rule of downloads. */
class DocumentControllerTest {

  private final DocumentController controller =
      new DocumentController(new DocumentConversionService(new FileSecurityService()));

  private static final List<DocumentSection> SECTIONS =
      List.of(new DocumentSection("Fußzeile", List.of("Text: Vielen Dank, {{kunde}}!")));

  @Test
  void aLetterFromWordImportsAsItsSectionsWithoutATemplate() throws Exception {
    byte[] file = de.billery.template.SectionFiles.docx(SECTIONS);
    ResponseEntity<?> imported =
        controller.importDocument(new MockMultipartFile("file", "Rechnung.docx", null, file));

    assertEquals(HttpStatus.OK, imported.getStatusCode());
    ExchangeDocument document = (ExchangeDocument) imported.getBody();
    assertEquals(SECTIONS, document.sections());
    assertEquals(null, document.template());
  }

  @Test
  void refusesAFileThatIsNoDocumentWithAMessage() {
    ResponseEntity<?> refused =
        controller.importDocument(
            new MockMultipartFile("file", "rechnung.docx", null, "kein zip".getBytes()));

    assertEquals(HttpStatus.BAD_REQUEST, refused.getStatusCode());
    assertTrue(message(refused).contains("DOCX"), message(refused));
  }

  @Test
  void theFileNameCannotBreakTheHeaderOrLeaveTheDownloadFolder() {
    assertEquals("a b c", DocumentController.fileName("a/b\\c"));
    assertEquals("Rechnung x", DocumentController.fileName("Rechnung\"\r\nx"));
    assertEquals("Vorlage", DocumentController.fileName("  "));
    assertEquals("Vorlage", DocumentController.fileName(null));
    assertEquals(100, DocumentController.fileName("x".repeat(300)).length());
  }

  @SuppressWarnings("unchecked")
  private static String message(ResponseEntity<?> response) {
    return ((Map<String, String>) response.getBody()).get("message");
  }
}
