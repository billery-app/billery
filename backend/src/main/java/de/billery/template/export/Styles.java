package de.billery.template.export;

import de.billery.template.export.ExportModel.Border;
import de.billery.template.export.ExportModel.RunStyle;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.xhtmlrenderer.css.constants.CSSName;
import org.xhtmlrenderer.css.constants.IdentValue;
import org.xhtmlrenderer.css.parser.FSColor;
import org.xhtmlrenderer.css.parser.FSRGBColor;
import org.xhtmlrenderer.css.style.CalculatedStyle;
import org.xhtmlrenderer.css.style.CssContext;
import org.xhtmlrenderer.css.style.derived.BorderPropertySet;
import org.xhtmlrenderer.css.style.derived.RectPropertySet;
import org.xhtmlrenderer.css.value.FontSpecification;
import org.xhtmlrenderer.pdf.ITextFSFont;
import org.xhtmlrenderer.render.Box;

/** Flying Saucer's computed styles in the terms of {@link ExportModel}: points, colours, flags. */
final class Styles {

  private static final Logger LOG = Logger.getLogger(Styles.class.getName());

  private static final Set<IdentValue> BOLD =
      Set.of(
          IdentValue.BOLD,
          IdentValue.BOLDER,
          IdentValue.FONT_WEIGHT_600,
          IdentValue.FONT_WEIGHT_700,
          IdentValue.FONT_WEIGHT_800,
          IdentValue.FONT_WEIGHT_900);

  private Styles() {}

  /**
   * Four sides in points.
   *
   * @param top top
   * @param right right
   * @param bottom bottom
   * @param left left
   */
  record Rect(double top, double right, double bottom, double left) {}

  static Rect rect(RectPropertySet set) {
    float d = LayoutReader.DOTS_PER_POINT;
    return set == null
        ? new Rect(0, 0, 0, 0)
        : new Rect(set.top() / d, set.right() / d, set.bottom() / d, set.left() / d);
  }

  /** {@code rrggbb}, or null for none and transparent. */
  static String color(FSColor color) {
    if (!(color instanceof FSRGBColor rgb) || FSRGBColor.TRANSPARENT.equals(rgb)) {
      return null;
    }
    return String.format(Locale.ROOT, "%02x%02x%02x", rgb.getRed(), rgb.getGreen(), rgb.getBlue());
  }

  /** The border above (or below) a box, or null when it has none. */
  static Border border(Box box, CssContext css, boolean top) {
    BorderPropertySet border = box.getBorder(css);
    if (border == null) {
      return null;
    }
    float width = top ? border.top() : border.bottom();
    IdentValue style = top ? border.topStyle() : border.bottomStyle();
    String color = color(top ? border.topColor() : border.bottomColor());
    if (width <= 0 || style == IdentValue.NONE || style == IdentValue.HIDDEN || color == null) {
      return null;
    }
    return new Border(width / LayoutReader.DOTS_PER_POINT, color);
  }

  static String align(CalculatedStyle style) {
    if (style == null) {
      return "left";
    }
    IdentValue align = style.getIdent(CSSName.TEXT_ALIGN);
    if (align == IdentValue.RIGHT) {
      return "right";
    }
    if (align == IdentValue.CENTER) {
      return "center";
    }
    return align == IdentValue.JUSTIFY ? "justify" : "left";
  }

  /** The line height as a multiple of the font size: 1.5 for {@code line-height: 1.5}. */
  static double lineFactor(CalculatedStyle style, CssContext css) {
    FontSpecification font = style == null ? null : style.getFontSpecification();
    if (font == null || font.size() <= 0) {
      return 1;
    }
    double factor = style.getLineHeight(css) / font.size();
    return factor < 0.8 || factor > 3 ? 1 : Math.round(factor * 20) / 20.0;
  }

  /** Whether text with this style is invisible ({@code visibility: hidden} or {@code collapse}). */
  static boolean hidden(CalculatedStyle style) {
    return style != null
        && (style.isIdent(CSSName.VISIBILITY, IdentValue.HIDDEN)
            || style.isIdent(CSSName.VISIBILITY, IdentValue.COLLAPSE));
  }

  static String verticalAlign(CalculatedStyle style) {
    IdentValue align = style == null ? null : style.getIdent(CSSName.VERTICAL_ALIGN);
    if (align == IdentValue.MIDDLE) {
      return "middle";
    }
    return align == IdentValue.BOTTOM ? "bottom" : "top";
  }

  /**
   * The character formatting of text in an element with this style, in the font the PDF really
   * uses: the PDF embeds Liberation Sans, Serif or Mono ({@code pdf.EmbeddedFonts}) for every
   * family, and these have the widths of Arial, Times New Roman and Courier New, which Word and
   * LibreOffice have, so lines break where they break in the PDF.
   */
  static RunStyle run(CalculatedStyle style, CssContext css) {
    if (style == null) {
      return new RunStyle("Arial", 10.5, "1f2937", false, false, false);
    }
    FontSpecification font = style.getFontSpecification();
    double size = font == null ? 10.5 : font.size() / LayoutReader.DOTS_PER_POINT;
    String used = usedFont(style, css);
    boolean bold =
        used != null ? used.contains("Bold") : font != null && BOLD.contains(font.fontWeight());
    boolean italic =
        used != null
            ? used.contains("Italic") || used.contains("Oblique")
            : font != null
                && (font.fontStyle() == IdentValue.ITALIC
                    || font.fontStyle() == IdentValue.OBLIQUE);
    String family = used != null ? familyOf(used) : "Arial";
    String color = color(style.getColor());
    boolean caps = style.isIdent(CSSName.TEXT_TRANSFORM, IdentValue.UPPERCASE);
    return new RunStyle(
        family, Math.round(size * 2) / 2.0, color == null ? "000000" : color, bold, italic, caps);
  }

  /** The PostScript name of the font the layout used, e.g. {@code LiberationSans-Bold}. */
  private static String usedFont(CalculatedStyle style, CssContext css) {
    try {
      if (style.getFSFont(css) instanceof ITextFSFont f && f.getFontDescription() != null) {
        return f.getFontDescription().getFont().getPostscriptFontName();
      }
    } catch (RuntimeException e) {
      // no font information: fall back to Arial and the CSS weight
      LOG.log(Level.FINE, "Font of a run unknown", e);
    }
    return null;
  }

  static String familyOf(String postscriptName) {
    if (postscriptName.startsWith("LiberationSerif")) {
      return "Times New Roman";
    }
    return postscriptName.startsWith("LiberationMono") ? "Courier New" : "Arial";
  }
}
