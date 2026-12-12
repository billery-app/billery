package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentNotFoundException;
import de.billery.pdf.TemplateExportRenderer;
import de.billery.storage.LocalFileStorage;
import de.billery.template.export.TemplateExporter;
import de.billery.template.export.TemplateImport;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

/** {@code GET /api/invoices/{id}/export}: a document as DOCX or ODT, as its PDF shows it. */
@TestDatabase
class DocumentWordExportTest {

  private static final String BLOCKS =
      "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,\"data\":{\"companyName\":\"{{firma}}\"},"
          + "\"config\":{}},"
          + "{\"id\":\"a\",\"type\":\"address\",\"order\":1,\"data\":{\"role\":\"receiver\","
          + "\"name\":\"{{kunde}}\"},\"config\":{}},"
          + "{\"id\":\"m\",\"type\":\"invoice-meta\",\"order\":2,\"data\":{},\"config\":{}},"
          + "{\"id\":\"i\",\"type\":\"line-items\",\"order\":3,\"data\":{\"columns\":["
          + "{\"key\":\"description\",\"label\":\"Beschreibung\",\"show\":true},"
          + "{\"key\":\"amount\",\"label\":\"Gesamt\",\"show\":true}]},\"config\":{}},"
          + "{\"id\":\"t\",\"type\":\"totals\",\"order\":4,\"data\":{},\"config\":{}}]";

  private DocumentWordExportController controller;
  private InvoiceController invoices;
  private int customer;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null, "Max", "Müller & Söhne", "12345", "Ort", "Weg", 1, "", "", "", "", null))
            .getId();
    LocalFileStorage files = new LocalFileStorage();
    controller =
        new DocumentWordExportController(
            TestWiring.invoiceRepository(),
            TestWiring.documentPdfService(),
            TestWiring.documentFileNames(),
            new TemplateExporter(
                new TemplateExportRenderer(
                    TestWiring.pdfGenerator(), TestWiring.ownerRepository(), files),
                files));
  }

  private InvoiceDto issuedInvoice() {
    InvoiceDto draft =
        invoices.createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(1)
                .items(
                    List.of(
                        TestFixtures.line("Fliesen legen", BigDecimal.ONE, BigDecimal.TEN).build()))
                .build());
    return invoices
        .updateInvoiceStatus(draft.id(), new StatusChangeRequest(2, null, null))
        .getBody();
  }

  @Test
  void anIssuedInvoiceIsItsPdfAsAnEditableCopyInBothFormats() throws Exception {
    InvoiceDto invoice = issuedInvoice();
    for (String format : List.of("docx", "odt")) {
      var response = controller.export(invoice.id(), format.toUpperCase());
      byte[] file = response.getBody();
      String text = text(file, "docx".equals(format) ? "word/document.xml" : "content.xml");

      assertTrue(text.contains(invoice.invoiceNumber()), format + ": the number");
      assertTrue(text.contains("Müller &amp; Söhne"), format + ": the customer, escaped");
      assertTrue(text.contains("Fliesen legen"), format + ": the line item");
      assertFalse(text.contains("bly_"), format + ": no field bookmarks in a document");
      assertNull(TemplateImport.read(file, format), format + ": not importable as a template");
      String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
      assertTrue(disposition.contains(invoice.invoiceNumber() + "." + format), disposition);
    }
  }

  @Test
  void anotherFormatOrAnUnknownDocumentIsRefused() {
    assertEquals(
        400,
        assertThrows(ApiException.class, () -> controller.export(issuedInvoice().id(), "pdf"))
            .status()
            .value());
    assertThrows(DocumentNotFoundException.class, () -> controller.export(999_999, "docx"));
  }

  private static String text(byte[] archive, String part) throws Exception {
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        if (part.equals(e.getName())) {
          return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
        }
      }
    }
    throw new AssertionError(part + " missing");
  }
}
