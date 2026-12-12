package de.billery.template.export;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The template data an exported file carries for its import: format version, document type,
 * margins, CSS and the blocks as stored, as custom document properties. Word limits a text property
 * to 255 characters, so long values are split into numbered parts. Word and LibreOffice keep custom
 * properties when they save, also when LibreOffice saves a DOCX as ODT or back.
 */
public final class TemplateProperties {

  /** Marks a file as a Billery template export, with the version of this format. */
  static final String FORMAT = "Billery-Vorlage";

  static final String VERSION = "1";

  private static final String TYPE = "Billery-Dokumenttyp";
  private static final String MARGINS = "Billery-Raender";
  private static final String BLOCKS = "Billery-Bloecke-";
  private static final String CSS = "Billery-CSS-";
  private static final int PART = 240;

  private TemplateProperties() {}

  /**
   * What an import reads back.
   *
   * @param documentTypeId the template's document type
   * @param margins top, right, bottom, left in millimetres
   * @param cssContent the template's own CSS
   * @param blocks the blocks in page order, as JSON
   */
  public record Stored(int documentTypeId, int[] margins, String cssContent, String blocks) {}

  /**
   * The properties of an export.
   *
   * @param stored the template data
   * @return name → value, in order
   */
  static Map<String, String> write(Stored stored) {
    Map<String, String> out = new LinkedHashMap<>();
    out.put(FORMAT, VERSION);
    out.put(TYPE, Integer.toString(stored.documentTypeId()));
    int[] m = stored.margins();
    out.put(MARGINS, m[0] + "," + m[1] + "," + m[2] + "," + m[3]);
    split(BLOCKS, stored.blocks(), out);
    split(CSS, stored.cssContent() == null ? "" : stored.cssContent(), out);
    return out;
  }

  /**
   * Reads the template data of a file.
   *
   * @param properties the file's custom properties
   * @return the data, or null if the file is no Billery template export
   */
  public static Stored read(Map<String, String> properties) {
    if (!VERSION.equals(properties.get(FORMAT))) {
      return null;
    }
    String blocks = join(BLOCKS, properties);
    if (blocks.isBlank()) {
      return null;
    }
    int type;
    int[] margins = new int[4];
    try {
      type = Integer.parseInt(properties.getOrDefault(TYPE, "1").trim());
      String[] parts = properties.getOrDefault(MARGINS, "").split(",");
      for (int i = 0; i < 4 && i < parts.length; i++) {
        margins[i] = Math.max(0, Math.min(100, Integer.parseInt(parts[i].trim())));
      }
    } catch (NumberFormatException e) {
      return null;
    }
    return new Stored(type, margins, join(CSS, properties), blocks);
  }

  private static void split(String prefix, String value, Map<String, String> out) {
    int part = 1;
    for (int i = 0; i < value.length(); i += PART, part++) {
      out.put(
          prefix + String.format("%03d", part),
          value.substring(i, Math.min(value.length(), i + PART)));
    }
  }

  private static String join(String prefix, Map<String, String> properties) {
    StringBuilder out = new StringBuilder();
    for (int part = 1; part < 10_000; part++) {
      String value = properties.get(prefix + String.format("%03d", part));
      if (value == null) {
        break;
      }
      out.append(value);
    }
    return out.toString();
  }
}
