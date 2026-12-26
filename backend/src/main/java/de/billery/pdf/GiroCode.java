package de.billery.pdf;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.EncodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import de.billery.data.Invoice;
import de.billery.data.Owner;
import de.billery.document.DocumentType;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.imageio.ImageIO;

/** Encodes a single EUR transfer as EPC 002 for both the XHTML snapshot and live preview. */
final class GiroCode {
  private static final Set<String> SEPA =
      Set.of(
          "AD", "AL", "AT", "BE", "BG", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GB",
          "GI", "GR", "HR", "HU", "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MC", "MD", "ME", "MK",
          "MT", "NL", "NO", "PL", "PT", "RO", "RS", "SE", "SI", "SK", "SM", "VA");

  private GiroCode() {}

  /** Read only the optional identifier configured in the payment block. */
  static String bankIdentifier(List<Map<String, Object>> blocks) {
    for (Map<String, Object> block : blocks) {
      if ("payment".equals(block.get("type"))
          && block.get("data") instanceof Map<?, ?> data
          && data.get("bic") instanceof String value) {
        return value;
      }
    }
    return "";
  }

  /** Missing or oversized transfer fields suppress the image instead of truncating payment data. */
  static String image(Owner owner, Invoice invoice, BigDecimal amount, String bic) {
    int type = invoice.getDocumentTypeId();
    if ((!DocumentType.isInvoice(type) && type != DocumentType.DUNNING)
        || owner == null
        || amount.stripTrailingZeros().scale() > 2
        || amount.signum() <= 0
        || amount.compareTo(new BigDecimal("999999999.99")) > 0) {
      return null;
    }
    String iban =
        Objects.toString(owner.getIban(), "").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    String name = Objects.toString(owner.getCompanyName(), "").strip();
    String number = Objects.toString(invoice.getDocumentNumber(), "").strip();
    String bank = bic.replace("{{bic}}", "").strip().toUpperCase(Locale.ROOT);
    if (!sepaAccount(iban)
        || name.isEmpty()
        || name.length() > 70
        || number.isEmpty()
        || number.length() > 140
        || (!bank.isEmpty() && !bank.matches("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?"))
        || (name + number + bank).chars().anyMatch(Character::isISOControl)) {
      return null;
    }
    String payload =
        String.join(
            "\n",
            "BCD",
            "002",
            "1",
            "SCT",
            bank,
            name,
            iban,
            "EUR" + amount.setScale(2).toPlainString(),
            "",
            "",
            number);
    return payload.getBytes(StandardCharsets.UTF_8).length <= 331 ? png(payload) : null;
  }

  /** Check the SEPA country and ISO 13616 checksum before offering a transfer. */
  private static boolean sepaAccount(String iban) {
    if (!iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}") || !SEPA.contains(iban.substring(0, 2))) {
      return false;
    }
    String rearranged = iban.substring(4) + iban.substring(0, 4);
    int remainder = 0;
    for (int i = 0; i < rearranged.length(); i++) {
      int digit = Character.digit(rearranged.charAt(i), 36);
      remainder = (remainder * (digit < 10 ? 10 : 100) + digit) % 97;
    }
    return remainder == 1;
  }

  /** Preserve the quiet zone and use the EPC-required medium error correction level. */
  private static String png(String payload) {
    try {
      Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
      hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
      hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
      // Start with the encoder's preferred mask. Some patterns confuse automatic finder detection.
      for (int mask = -1; mask < 8; mask++) {
        if (mask >= 0) {
          hints.put(EncodeHintType.QR_MASK_PATTERN, mask);
        }
        byte[] bytes =
            render(new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 400, 400, hints));
        if (readable(bytes, payload)) {
          return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
        }
      }
      return null;
    } catch (WriterException | IOException e) {
      throw new IllegalStateException("Cannot render EPC QR", e);
    }
  }

  /** Check the actual PNG with automatic detection before freezing it in a document. */
  private static boolean readable(byte[] png, String payload) throws IOException {
    BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
    int width = image.getWidth();
    int height = image.getHeight();
    int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
    RGBLuminanceSource source = new RGBLuminanceSource(width, height, pixels);
    try {
      return payload.equals(
          new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText());
    } catch (ReaderException unreadable) {
      return false;
    }
  }

  /** Write lossless black and white modules without resampling. */
  private static byte[] render(BitMatrix matrix) throws IOException {
    BufferedImage image =
        new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
    for (int y = 0; y < matrix.getHeight(); y++) {
      for (int x = 0; x < matrix.getWidth(); x++) {
        image.setRGB(x, y, matrix.get(x, y) ? 0 : 0xffffff);
      }
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(image, "png", bytes);
    return bytes.toByteArray();
  }
}
