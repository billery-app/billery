package de.billery.pdf;

import de.billery.einvoice.XmlChars;
import de.billery.storage.FileStorage;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.xhtmlrenderer.pdf.ITextOutputDevice;
import org.xhtmlrenderer.pdf.ITextRenderer;
import org.xhtmlrenderer.pdf.PdfAConformance;
import org.xml.sax.InputSource;

/**
 * Turns the XHTML of a document into a PDF with Flying Saucer: PDF/A-3b, embedded fonts, no
 * external DTD or entities, images only from the upload directory ({@link RestrictedUserAgent}).
 * Out of {@link TemplateBasedPdfGenerator} (#84).
 */
final class XhtmlToPdf {

  private static final Logger LOGGER = Logger.getLogger(XhtmlToPdf.class.getName());

  private final FileStorage files;

  /**
   * @param files the upload directory, the only source of images (logos)
   */
  XhtmlToPdf(FileStorage files) {
    this.files = files;
  }

  /**
   * Renders XHTML as a PDF/A-3b.
   *
   * @param html well-formed XHTML (see {@link #fixSelfClosingTags})
   * @return the PDF
   * @throws Exception if the XHTML cannot be parsed or laid out
   */
  byte[] convert(String html) throws Exception {
    ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
    ITextRenderer renderer = laidOut(html, true);
    try {
      renderer.createPDF(outputStream);
    } catch (Exception e) {
      LOGGER.log(Level.SEVERE, "PDF Generator: Error during PDF conversion", e);
      throw e;
    }
    return outputStream.toByteArray();
  }

  /**
   * Parses and lays out XHTML exactly as for the PDF, without writing one: the template export
   * ({@link TemplateExportRenderer}) reads the computed styles and widths from the result.
   *
   * @param html well-formed XHTML
   * @param pdfA whether to prepare a PDF/A-3b (fonts, output intent)
   * @return the renderer after {@code layout()}, its root box ready to walk
   * @throws Exception if the XHTML cannot be parsed or laid out
   */
  ITextRenderer laidOut(String html, boolean pdfA) throws Exception {
    // Template content is user input: load logos from the upload directory only, never from the
    // network or other local files (see RestrictedUserAgent).
    ITextOutputDevice outputDevice = new ITextOutputDevice(ITextRenderer.DEFAULT_DOTS_PER_POINT);
    RestrictedUserAgent userAgent =
        new RestrictedUserAgent(outputDevice, ITextRenderer.DEFAULT_DOTS_PER_PIXEL, files::read);
    ITextRenderer renderer =
        new ITextRenderer(
            ITextRenderer.DEFAULT_DOTS_PER_POINT,
            ITextRenderer.DEFAULT_DOTS_PER_PIXEL,
            outputDevice,
            userAgent);
    if (pdfA) {
      // Every document is PDF/A-3b (ISO 19005-3): fonts embedded, sRGB output intent and XMP
      // metadata (both set by Flying Saucer). Issued invoices get their e-invoice XML attached
      // afterwards (FacturXEmbedder), which PDF/A-3 allows.
      renderer.setPdfAConformance(PdfAConformance.PDF_A_3B);
    }
    EmbeddedFonts.install(renderer.getFontResolver());
    try {
      renderer.setDocument(parse(html));
      renderer.layout();
    } catch (Exception e) {
      LOGGER.log(Level.SEVERE, "PDF Generator: Error during layout", e);
      throw e;
    }
    return renderer;
  }

  /**
   * Parses XHTML without fetching the DOCTYPE or resolving external entities.
   *
   * @param html the document
   * @return the DOM
   * @throws Exception if it is not well-formed
   */
  static Document parse(String html) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    // The XHTML DOCTYPE points at w3.org. Never fetch it: rendering must work offline (desktop)
    // and must not resolve external entities. Only XML's built-in entities are used.
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    DocumentBuilder builder = factory.newDocumentBuilder();
    // Control characters pasted into names or notes are not allowed in XML and would make the
    // parse fail; they are dropped here, so stored snapshots render as well.
    return builder.parse(new InputSource(new StringReader(XmlChars.clean(html))));
  }

  /**
   * Closes the void elements the XHTML parser of Flying Saucer needs closed ({@code <br>}, {@code
   * <hr>}, {@code <img …>}). The images are closed by a scan, not a regular expression: every
   * {@code <img} is closed at its first {@code >}, and once one has no {@code >} the later ones
   * cannot have one either, so the scan ends there. One pass over the text, whatever it contains;
   * the former pattern {@code <img([^>]*?)/?>} backtracked polynomially on many unclosed {@code
   * <img} (CodeQL java/polynomial-redos), and so would any pattern searching each of them to the
   * end.
   *
   * @param html the rendered document
   * @return the same document with those elements self-closed
   */
  static String fixSelfClosingTags(String html) {
    if (html == null) {
      return html;
    }
    String closed = html.replace("<br>", "<br/>").replace("<hr>", "<hr/>");
    StringBuilder out = new StringBuilder(closed.length() + 16);
    int from = 0;
    int tag = closed.indexOf("<img", from);
    while (tag >= 0) {
      int end = closed.indexOf('>', tag);
      if (end < 0) {
        break;
      }
      int attributesEnd = closed.charAt(end - 1) == '/' && end - 1 >= tag + 4 ? end - 1 : end;
      out.append(closed, from, attributesEnd).append("/>");
      from = end + 1;
      tag = closed.indexOf("<img", from);
    }
    return out.append(closed, from, closed.length()).toString();
  }
}
