package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestWiring;
import de.billery.api.controller.TemplateExportController.TemplateExportRequest;
import de.billery.api.error.ApiException;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.pdf.TemplateExportRenderer;
import de.billery.storage.LocalFileStorage;
import de.billery.template.export.TemplateExporter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** {@code POST /api/templates/{id}/export}: the download, and what it refuses. */
@TestDatabase
class TemplateExportControllerTest {

  private final TemplateExportController controller =
      new TemplateExportController(
          TestWiring.templateRepository(),
          new TemplateExporter(
              new TemplateExportRenderer(
                  TestWiring.pdfGenerator(), TestWiring.ownerRepository(), new LocalFileStorage()),
              new LocalFileStorage()));

  private int template() {
    InvoiceTemplate t = new InvoiceTemplate();
    t.setName("Rechnung/Modern");
    t.setDocumentTypeId(1);
    t.setBlocks(
        "[{\"id\":\"f\",\"type\":\"footer\",\"order\":0,\"data\":{\"text\":\"Danke, {{kunde}}!\"},"
            + "\"config\":{}}]");
    return TestWiring.templateRepository().save(t).getId();
  }

  @Test
  void theDownloadIsNamedAfterTheTemplate() throws Exception {
    var response =
        controller.export(
            template(), new TemplateExportRequest("ODT", Map.of("footer", List.of("text"))));

    String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
    assertTrue(disposition.contains("Rechnung Modern.odt"), disposition);
    assertTrue(response.getBody().length > 0);
  }

  @Test
  void anUnknownFormatFieldOrTemplateIsRefused() {
    int id = template();
    assertEquals(
        "exchange.formatUnknown",
        assertThrows(
                ApiException.class,
                () -> controller.export(id, new TemplateExportRequest("pdf", Map.of())))
            .userMessage()
            .code()
            .code());
    assertEquals(
        400,
        assertThrows(
                ApiException.class,
                () ->
                    controller.export(
                        id, new TemplateExportRequest("docx", Map.of("footer", List.of("a b")))))
            .status()
            .value());
    assertEquals(
        404,
        assertThrows(
                ApiException.class,
                () -> controller.export(999_999, new TemplateExportRequest("docx", Map.of())))
            .status()
            .value());
  }
}
