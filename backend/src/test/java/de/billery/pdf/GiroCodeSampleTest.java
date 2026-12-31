package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.repository.OwnerRepository;
import de.billery.storage.LocalFileStorage;
import java.io.StringWriter;
import java.util.List;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

/**
 * Sample data never becomes a payment code (#141). The template export (DOCX / ODT) and the exact
 * PDF preview without a chosen document render the preview's sample document ({@code MUSTER-0001},
 * sample amounts). With {@code showGiroCode} on, neither may carry a GiroCode: it would hold the
 * company's real IBAN with an invented amount and reference. The export must also keep working
 * without any company.
 */
@TestDatabase
class GiroCodeSampleTest {

  private static final String IBAN = "DE02120300000000202051";
  private static final String SAMPLE_NUMBER = "MUSTER-0001";

  @BeforeEach
  void company() {
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(TestFixtures.owner());
  }

  @Test
  void theTemplateExportLayoutHasNoCodeWithACompany() throws Exception {
    for (int type : new int[] {DocumentType.INVOICE, DocumentType.DUNNING}) {
      String html = exportLayout(template(type));

      assertTrue(
          html.replaceAll("\\s+", "").contains(IBAN), "the company's IBAN is printed: " + type);
      assertNoCode(html, "export of type " + type);
    }
  }

  @Test
  void theTemplateExportLayoutWorksAndHasNoCodeWithoutACompany() throws Exception {
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));

    for (int type : new int[] {DocumentType.INVOICE, DocumentType.DUNNING}) {
      String html = exportLayout(template(type));

      assertTrue(html.contains("invoice-box"), "the export is laid out without a company");
      assertNoCode(html, "export of type " + type + " without a company");
    }
  }

  @Test
  void theSamplePreviewHtmlHasNoCode() throws Exception {
    for (int type : new int[] {DocumentType.INVOICE, DocumentType.DUNNING}) {
      String html = TestWiring.pdfGenerator().generateTemplatePreviewHtml(template(type), null);

      assertTrue(html.contains(SAMPLE_NUMBER), "the sample document is rendered: " + type);
      assertNoCode(html, "sample preview of type " + type);
    }
  }

  @Test
  void theSamplePreviewPdfHasNoCode() throws Exception {
    for (int type : new int[] {DocumentType.INVOICE, DocumentType.DUNNING}) {
      byte[] pdf = TestWiring.pdfGenerator().generateTemplatePreviewPdf(template(type), null);

      assertTrue(new String(pdf, 0, 4).startsWith("%PDF"), "a PDF for type " + type);
      // reads QR codes only if the PDF holds an image at all (the company has no logo)
      assertEquals(
          List.of(),
          GiroCodeReader.payloadsOfPdf(pdf),
          "no payment code in the sample PDF of type " + type);
    }
  }

  // ---- helpers ---------------------------------------------------------------------------------

  /** An unsaved standard invoice template of the given type, {@code showGiroCode} on. */
  private static InvoiceTemplate template(int type) throws Exception {
    InvoiceTemplate t = new InvoiceTemplate();
    t.setName("Vorlage " + type);
    t.setDocumentTypeId(type);
    t.setBlocks(GiroCodeLayoutTest.standardInvoiceBlocks(true, null));
    t.setMarginTopMm(20);
    t.setMarginRightMm(20);
    t.setMarginBottomMm(20);
    t.setMarginLeftMm(20);
    return t;
  }

  /** {@code TemplateExportRenderer.layout(template).document()}, serialised. */
  private static String exportLayout(InvoiceTemplate template) throws Exception {
    TemplateExportRenderer renderer =
        new TemplateExportRenderer(
            TestWiring.pdfGenerator(), TestWiring.ownerRepository(), new LocalFileStorage());
    Document document = renderer.layout(template).document();
    StringWriter out = new StringWriter();
    TransformerFactory.newInstance()
        .newTransformer()
        .transform(new DOMSource(document), new StreamResult(out));
    return out.toString();
  }

  private static void assertNoCode(String html, String what) {
    assertEquals(List.of(), GiroCodeReader.giroImages(html), what + ": no GiroCode image");
    assertFalse(html.contains("data:image/png"), what + ": no embedded image at all");
    assertFalse(html.contains("BCD\n002"), what + ": no EPC payload");
  }
}
