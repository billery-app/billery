package de.billery.pdf;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reading a template block's settings (the JSON {@code config} of a block, and its {@code format}
 * map from the editor's format toolbar) and turning them into CSS. Out of {@link
 * TemplateBasedPdfGenerator} (#84). Every value is checked before it reaches a {@code style}
 * attribute: colors must be hex, font names plain. The editor's preview builds the same
 * declarations ({@code blockRegistry.ts}); {@code TemplateParityTest} compares both.
 */
final class BlockConfig {

  /** Hex colors only: config values end up inside {@code style} attributes. */
  private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9a-fA-F]{3,8}$");

  /** Font family names (letters, digits, spaces, commas, quotes, hyphens). */
  private static final Pattern FONT_FAMILY = Pattern.compile("^[A-Za-z0-9 ,'-]{1,60}$");

  private BlockConfig() {}

  static String text(Map<String, Object> map, String key, String defaultValue) {
    if (map == null || !map.containsKey(key)) {
      return defaultValue;
    }
    Object value = map.get(key);
    return value != null ? value.toString() : defaultValue;
  }

  static Boolean flag(Map<String, Object> map, String key, boolean defaultValue) {
    if (map == null || !map.containsKey(key)) {
      return defaultValue;
    }
    Object value = map.get(key);
    if (value instanceof Boolean) {
      return (Boolean) value;
    }
    return defaultValue;
  }

  static double number(Map<String, Object> map, String key, double defaultValue) {
    if (map == null || !map.containsKey(key)) {
      return defaultValue;
    }
    Object value = map.get(key);
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }
    return defaultValue;
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> format(Map<String, Object> config) {
    if (config == null) {
      return new HashMap<>();
    }
    Object formatObj = config.get("format");
    if (formatObj instanceof Map) {
      return (Map<String, Object>) formatObj;
    }
    return new HashMap<>();
  }

  static double fontSize(Map<String, Object> config, double defaultPt) {
    return number(format(config), "fontSize", defaultPt);
  }

  static String fontColor(Map<String, Object> config, String defaultColor) {
    return safeColor(text(format(config), "fontColor", ""), defaultColor);
  }

  static String fontFamily(Map<String, Object> config, String defaultFamily) {
    String family = text(format(config), "fontFamily", "");
    return FONT_FAMILY.matcher(family).matches() ? family : defaultFamily;
  }

  /**
   * Returns the value when it is a hex color, else the fallback. Mirrors {@code safeColor} in the
   * editor's {@code blockRegistry.ts}.
   *
   * @param value user-entered color
   * @param fallback color used for anything else
   * @return a color that is safe to put into CSS
   */
  static String safeColor(String value, String fallback) {
    return value != null && HEX_COLOR.matcher(value).matches() ? value : fallback;
  }

  /**
   * CSS for the body text of a block from its format settings (the editor's format toolbar). The
   * template editor preview builds the same declarations ({@code blockRegistry.ts > bodyStyle}).
   *
   * @param config the block config with an optional {@code format} map
   * @param defaultPt font size when the block has none
   * @param defaultColor font color when the block has none
   * @return {@code font-size}, {@code color}, {@code font-weight} and {@code font-family}
   */
  static String bodyStyle(Map<String, Object> config, double defaultPt, String defaultColor) {
    return bodyStyle(config, fontSize(config, defaultPt), defaultPt, defaultColor);
  }

  /**
   * Font size of the invoice-meta body text. The block's format size means the body text; the title
   * is derived from it. Older editors stored the title size (18pt by default) there, which rendered
   * the whole block at that size: values of 16pt and more are read as such a title size. Mirrors
   * {@code blockModel.ts > migrateBlock}.
   *
   * @param stored the format font size stored in the block
   * @return the body font size in pt
   */
  static double metaBodyFontSizeOf(double stored) {
    return stored >= 16 ? Math.round(stored * 7 / 12 * 2) / 2.0 : stored;
  }

  /** Body font size of an invoice-meta block config ({@link #metaBodyFontSizeOf}). */
  static double metaBodyFontSize(Map<String, Object> config) {
    return metaBodyFontSizeOf(fontSize(config, 10.5));
  }

  /** Body-text CSS with an explicit font size (see {@link #bodyStyle(Map, double, String)}). */
  static String bodyStyle(
      Map<String, Object> config, double fontSize, double defaultPt, String defaultColor) {
    double fs = fontSize > 0 ? fontSize : defaultPt;
    String fc = fontColor(config, defaultColor);
    String ff = fontFamily(config, "Inter");
    String fw = "bold".equals(text(format(config), "fontWeight", "")) ? "bold" : "normal";
    return "font-size: "
        + points(fs)
        + "; color: "
        + fc
        + "; font-weight: "
        + fw
        + "; font-family: "
        + ff
        + ", "
        + genericFontFamily(ff)
        + ";";
  }

  /**
   * Generic CSS family for a font name. The PDF renderer only has the standard PDF fonts and picks
   * one by the generic family, so a serif choice (Georgia, Times New Roman) prints in Times and a
   * monospace one in Courier instead of falling back to Helvetica. Mirrors {@code blockRegistry.ts
   * > genericFontFamily}.
   *
   * @param family the configured font name
   * @return {@code serif}, {@code monospace} or {@code sans-serif}
   */
  static String genericFontFamily(String family) {
    String f = family == null ? "" : family.toLowerCase(Locale.ROOT);
    if (f.contains("georgia") || f.contains("times")) {
      return "serif";
    }
    if (f.contains("courier")) {
      return "monospace";
    }
    return "sans-serif";
  }

  static String points(double pt) {
    if (pt == (long) pt) {
      return String.valueOf((long) pt) + "pt";
    }
    return String.format("%.2f", pt).replace(',', '.') + "pt";
  }
}
