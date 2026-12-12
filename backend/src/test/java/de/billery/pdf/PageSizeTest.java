package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

/** Documents are printed in Germany: every PDF page is A4. */
@TestDatabase
class PageSizeTest {

  @Test
  void aDocumentIsA4() throws Exception {
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    InvoiceTemplate t = new InvoiceTemplate();
    t.setDocumentTypeId(1);
    t.setMarginTopMm(20);
    t.setMarginRightMm(20);
    t.setMarginBottomMm(20);
    t.setMarginLeftMm(20);
    t.setBlocks(
        "[{\"id\":\"f\",\"type\":\"footer\",\"order\":0,\"data\":{\"text\":\"Danke\"},"
            + "\"config\":{}}]");

    byte[] pdf = TestWiring.pdfGenerator().generateTemplatePreviewPdf(t, null);

    try (PDDocument doc = Loader.loadPDF(pdf)) {
      PDRectangle page = doc.getPage(0).getMediaBox();
      assertEquals(PDRectangle.A4.getWidth(), page.getWidth(), 1, "width");
      assertEquals(PDRectangle.A4.getHeight(), page.getHeight(), 1, "height");
    }
  }
}
