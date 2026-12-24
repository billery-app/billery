package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * Reads the GiroCode (EPC QR code, #141) back out of what Billery renders: the {@code <img
 * class="giro-code">} of the HTML or the images of a PDF. The QR matrix is decoded with ZXing Core,
 * the library the renderer uses to draw it; it is reached by reflection, so these tests compile
 * before the dependency exists and fail on the missing image first. Without ZXing on the class path
 * the decoding throws instead of skipping.
 *
 * <p>The decoded payload is checked against EPC069-12 version 002 (SEPA credit transfer, UTF-8):
 * service tag, version, character set, identification, optional BIC, name, IBAN, amount in EUR, an
 * empty purpose and structured reference, and the invoice number as unstructured remittance.
 */
public final class GiroCodeReader {

  private static final Pattern GIRO_IMG =
      Pattern.compile("<img\\b[^>]*\\bclass=\"[^\"]*\\bgiro-code\\b[^\"]*\"[^>]*>");
  private static final Pattern PNG_SRC =
      Pattern.compile("\\bsrc=\"data:image/png;base64,([A-Za-z0-9+/=\\s]+)\"");
  private static final Pattern EUR_AMOUNT = Pattern.compile("EUR(\\d{1,9}(?:\\.\\d{1,2})?)");

  private GiroCodeReader() {}

  /**
   * The {@code <img class="giro-code">} tags of rendered HTML.
   *
   * @param html the rendered document or block
   * @return every GiroCode image tag, in document order
   */
  public static List<String> giroImages(String html) {
    List<String> tags = new ArrayList<>();
    Matcher m = GIRO_IMG.matcher(html);
    while (m.find()) {
      tags.add(m.group());
    }
    return tags;
  }

  /**
   * Decodes the one GiroCode of rendered HTML. Fails if there is none, more than one, or its source
   * is no embedded PNG.
   *
   * @param html the rendered document or block
   * @return the EPC payload
   * @throws Exception if the image cannot be read
   */
  public static String payloadOfHtml(String html) throws Exception {
    List<String> tags = giroImages(html);
    assertEquals(1, tags.size(), "genau ein GiroCode-Bild (<img class=\"giro-code\">) in: " + html);
    Matcher src = PNG_SRC.matcher(tags.get(0));
    assertTrue(src.find(), "der GiroCode ist ein eingebettetes PNG: " + tags.get(0));
    return payloadOfPng(src.group(1));
  }

  /**
   * Decodes the GiroCode of a {@code data:image/png;base64,…} URI, as the preview endpoint answers.
   *
   * @param dataUri the image
   * @return the EPC payload
   * @throws Exception if the image cannot be read
   */
  public static String payloadOfDataUri(String dataUri) throws Exception {
    String prefix = "data:image/png;base64,";
    assertNotNull(dataUri, "ein GiroCode-Bild");
    assertTrue(dataUri.startsWith(prefix), "ein PNG als data-URI: " + dataUri);
    return payloadOfPng(dataUri.substring(prefix.length()));
  }

  private static String payloadOfPng(String base64) throws Exception {
    byte[] png = Base64.getMimeDecoder().decode(base64);
    BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
    assertNotNull(image, "das PNG des GiroCodes lässt sich lesen");
    String payload = decode(image);
    assertNotNull(payload, "das PNG enthält einen lesbaren QR-Code");
    return payload;
  }

  /**
   * Decodes every QR code among the images of a PDF. Images that hold no QR code (a logo) are left
   * out; without any image ZXing is not touched.
   *
   * @param pdf the PDF as downloaded
   * @return the payloads, in page order
   * @throws Exception if the PDF cannot be read
   */
  public static List<String> payloadsOfPdf(byte[] pdf) throws Exception {
    List<String> payloads = new ArrayList<>();
    for (BufferedImage image : images(pdf)) {
      String payload = decode(image);
      if (payload != null) {
        payloads.add(payload);
      }
    }
    return payloads;
  }

  /**
   * Decodes the one GiroCode of a PDF. Fails first if the PDF has no image at all.
   *
   * @param pdf the PDF as downloaded
   * @return the EPC payload
   * @throws Exception if the PDF cannot be read
   */
  public static String payloadOfPdf(byte[] pdf) throws Exception {
    assertFalse(images(pdf).isEmpty(), "das PDF enthält kein Bild, also keinen GiroCode");
    List<String> payloads = payloadsOfPdf(pdf);
    assertEquals(1, payloads.size(), "genau ein lesbarer QR-Code im PDF: " + payloads);
    return payloads.get(0);
  }

  /**
   * The pages (counted from 1) whose images hold a readable QR code. Fails first if the PDF has no
   * image at all, so ZXing is only touched once there is an image to read.
   *
   * @param pdf the PDF as downloaded
   * @return the page numbers, ascending
   * @throws Exception if the PDF cannot be read
   */
  public static List<Integer> pagesWithCode(byte[] pdf) throws Exception {
    assertFalse(images(pdf).isEmpty(), "das PDF enthält kein Bild, also keinen GiroCode");
    List<Integer> pages = new ArrayList<>();
    try (PDDocument document = Loader.loadPDF(pdf)) {
      for (int i = 0; i < document.getNumberOfPages(); i++) {
        List<BufferedImage> images = new ArrayList<>();
        collect(document.getPage(i).getResources(), images);
        for (BufferedImage image : images) {
          if (decode(image) != null) {
            pages.add(i + 1);
            break;
          }
        }
      }
    }
    return pages;
  }

  /**
   * Asserts an EPC payload (version 002, UTF-8, SEPA credit transfer).
   *
   * @param payload the decoded QR text
   * @param bic the expected BIC, empty when it must be left out
   * @param name the expected beneficiary
   * @param iban the expected IBAN, without spaces
   * @param amount the expected amount in EUR, e.g. {@code "105.00"}
   * @param reference the expected unstructured remittance (the invoice number)
   */
  public static void assertTransfer(
      String payload, String bic, String name, String iban, String amount, String reference) {
    String[] lines = payload.split("\r?\n", -1);
    assertTrue(lines.length >= 11, "elf Zeilen bis zum Verwendungszweck: " + payload);
    assertEquals("BCD", lines[0], "service tag");
    assertEquals("002", lines[1], "EPC version 002 (BIC optional)");
    assertEquals("1", lines[2], "character set UTF-8");
    assertEquals("SCT", lines[3], "SEPA credit transfer");
    assertEquals(bic, lines[4], "BIC");
    assertEquals(name, lines[5], "beneficiary");
    assertEquals(iban, lines[6], "IBAN without spaces");
    Matcher eur = EUR_AMOUNT.matcher(lines[7]);
    assertTrue(eur.matches(), "amount as EUR with a dot and at most two decimals: " + lines[7]);
    assertEquals(
        0,
        new BigDecimal(amount).compareTo(new BigDecimal(eur.group(1))),
        "amount: expected " + amount + ", encoded " + lines[7]);
    assertEquals("", lines[8], "no purpose code");
    assertEquals("", lines[9], "no structured creditor reference");
    assertEquals(reference, lines[10], "the invoice number as remittance information");
    assertTrue(
        payload.getBytes(StandardCharsets.UTF_8).length <= 331, "EPC payload at most 331 bytes");
  }

  private static List<BufferedImage> images(byte[] pdf) throws IOException {
    List<BufferedImage> images = new ArrayList<>();
    try (PDDocument document = Loader.loadPDF(pdf)) {
      for (PDPage page : document.getPages()) {
        collect(page.getResources(), images);
      }
    }
    return images;
  }

  private static void collect(PDResources resources, List<BufferedImage> images)
      throws IOException {
    if (resources == null) {
      return;
    }
    for (COSName name : resources.getXObjectNames()) {
      PDXObject object = resources.getXObject(name);
      if (object instanceof PDImageXObject image) {
        images.add(image.getImage());
      } else if (object instanceof PDFormXObject form) {
        collect(form.getResources(), images);
      }
    }
  }

  /**
   * Decodes a QR code with ZXing Core. The image is drawn on white with a quiet zone and enlarged
   * without smoothing, so a code drawn with one pixel per module is read as well.
   *
   * @return the text, or {@code null} if the image holds no QR code
   */
  private static String decode(BufferedImage source) throws Exception {
    int scale = Math.max(1, (int) Math.ceil(400.0 / Math.max(source.getWidth(), 1)));
    int width = source.getWidth() * scale;
    int height = source.getHeight() * scale;
    int margin = Math.max(width, height) / 5;
    BufferedImage canvas =
        new BufferedImage(width + 2 * margin, height + 2 * margin, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = canvas.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    g.drawImage(source, margin, margin, width, height, null);
    g.dispose();
    int[] pixels =
        canvas.getRGB(0, 0, canvas.getWidth(), canvas.getHeight(), null, 0, canvas.getWidth());

    ClassLoader loader = GiroCodeReader.class.getClassLoader();
    Class<?> luminance = Class.forName("com.google.zxing.LuminanceSource", true, loader);
    Class<?> binarizer = Class.forName("com.google.zxing.Binarizer", true, loader);
    Class<?> bitmap = Class.forName("com.google.zxing.BinaryBitmap", true, loader);
    Class<?> hintType = Class.forName("com.google.zxing.DecodeHintType", true, loader);
    Object luminanceSource =
        Class.forName("com.google.zxing.RGBLuminanceSource", true, loader)
            .getConstructor(int.class, int.class, int[].class)
            .newInstance(canvas.getWidth(), canvas.getHeight(), pixels);
    Object binarized =
        Class.forName("com.google.zxing.common.HybridBinarizer", true, loader)
            .getConstructor(luminance)
            .newInstance(luminanceSource);
    Object binary = bitmap.getConstructor(binarizer).newInstance(binarized);
    Map<Object, Object> hints =
        Map.of(hint(hintType, "CHARACTER_SET"), "UTF-8", hint(hintType, "TRY_HARDER"), true);
    Object reader =
        Class.forName("com.google.zxing.qrcode.QRCodeReader", true, loader)
            .getConstructor()
            .newInstance();
    try {
      Object result =
          reader.getClass().getMethod("decode", bitmap, Map.class).invoke(reader, binary, hints);
      return (String) result.getClass().getMethod("getText").invoke(result);
    } catch (InvocationTargetException e) {
      // NotFound-, Checksum- or FormatException: this image holds no readable QR code
      if (Class.forName("com.google.zxing.ReaderException", true, loader)
          .isInstance(e.getCause())) {
        return null;
      }
      throw e;
    }
  }

  /** A constant of ZXing's {@code DecodeHintType}, looked up by name. */
  @SuppressWarnings({"unchecked", "rawtypes"})
  private static Object hint(Class<?> hintType, String name) {
    return Enum.valueOf((Class) hintType, name);
  }
}
