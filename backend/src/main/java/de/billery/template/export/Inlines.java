package de.billery.template.export;

import de.billery.template.export.ExportModel.Break;
import de.billery.template.export.ExportModel.Image;
import de.billery.template.export.ExportModel.Inline;
import de.billery.template.export.ExportModel.MarkEnd;
import de.billery.template.export.ExportModel.MarkStart;
import de.billery.template.export.ExportModel.RunStyle;
import de.billery.template.export.ExportModel.Text;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.w3c.dom.Element;
import org.xhtmlrenderer.css.style.CalculatedStyle;
import org.xhtmlrenderer.css.style.CssContext;
import org.xhtmlrenderer.render.Box;

/**
 * Text, line breaks and images inside a paragraph. HTML whitespace collapses as in the browser; the
 * private-use markers of {@link ExportMarkers} become bookmark starts and ends, the masked {@code
 * {{} becomes {@code {{} again. A field may span paragraphs, so the open bookmark is remembered
 * across them.
 */
final class Inlines {

  private static final Logger LOG = Logger.getLogger(Inlines.class.getName());

  private final ImageSource images;
  private final CssContext css;

  /** The bookmark a field opened and not yet closed; empty when none is open. */
  private String open = "";

  /** Reads an image the template shows (the upload storage, as for the PDF). */
  @FunctionalInterface
  interface ImageSource {
    /**
     * @param src the {@code src} of the image
     * @return its bytes, empty if it cannot be read
     * @throws IOException if the storage fails
     */
    Optional<byte[]> read(String src) throws IOException;
  }

  Inlines(ImageSource images, CssContext css) {
    this.images = images;
    this.css = css;
  }

  /**
   * Adds the text of a text node.
   *
   * @param raw the node's text
   * @param style the computed style of its element
   * @param into the paragraph
   */
  void text(String raw, CalculatedStyle style, List<Inline> into) {
    String text = raw.replaceAll("[ \\t\\r\\n]+", " ");
    if (atLineStart(into)) {
      text = text.stripLeading();
    }
    RunStyle run = Styles.run(style, css);
    // hidden text (visibility: hidden, which keeps its box) is not on the PDF, so not in the file
    boolean hidden = Styles.hidden(style);
    StringBuilder pending = new StringBuilder();
    int i = 0;
    while (i < text.length()) {
      char c = text.charAt(i);
      int end = c == ExportMarkers.START ? text.indexOf(ExportMarkers.NAME_END, i) : -1;
      if (end >= 0) {
        add(pending, run, into);
        open = text.substring(i + 1, end);
        into.add(new MarkStart(open));
        i = end;
      } else if (c == ExportMarkers.END) {
        add(pending, run, into);
        if (!open.isEmpty()) {
          into.add(new MarkEnd(open));
          open = "";
        }
      } else if (hidden) {
        // the field's bookmark stays, its hidden text does not
        i++;
        continue;
      } else if (c == ExportMarkers.MASK) {
        pending.append("{{");
      } else if (c != ExportMarkers.NAME_END && c != ExportMarkers.START) {
        // a broken marker (a start without name end) is dropped, its text kept
        pending.append(c);
      }
      i++;
    }
    add(pending, run, into);
  }

  /**
   * Adds an image the size it has on the page; one that cannot be read is left out.
   *
   * @param img the {@code img} element
   * @param box its box, null if it was not laid out
   * @param into the paragraph
   */
  void image(Element img, Box box, List<Inline> into) {
    if (box == null || Styles.hidden(box.getStyle())) {
      return;
    }
    try {
      Optional<byte[]> data = images.read(img.getAttribute("src"));
      String extension = data.map(Inlines::extension).orElse(null);
      if (extension != null) {
        float d = LayoutReader.DOTS_PER_POINT;
        into.add(new Image(data.get(), extension, box.getWidth() / d, box.getHeight() / d));
      }
    } catch (IOException e) {
      // the export goes on without the logo, as the PDF would show none either
      LOG.log(Level.FINE, "Logo left out of the export", e);
    }
  }

  /** Whether a paragraph shows anything (text, a break inside text, an image). */
  boolean visible(List<Inline> inlines) {
    return inlines.stream()
        .anyMatch(i -> i instanceof Image || i instanceof Text t && !t.text().isBlank());
  }

  private static boolean atLineStart(List<Inline> into) {
    for (int i = into.size() - 1; i >= 0; i--) {
      Inline last = into.get(i);
      if (last instanceof Text t) {
        return t.text().isEmpty() || t.text().endsWith(" ");
      }
      if (last instanceof Break || last instanceof Image) {
        return last instanceof Break;
      }
    }
    return true;
  }

  private static void add(StringBuilder pending, RunStyle run, List<Inline> into) {
    if (!pending.isEmpty()) {
      into.add(new Text(pending.toString(), run));
      pending.setLength(0);
    }
  }

  /** The image type from its first bytes; null for anything else (no SVG in a document). */
  static String extension(byte[] data) {
    if (data.length > 4 && (data[0] & 0xff) == 0x89 && data[1] == 'P' && data[2] == 'N') {
      return "png";
    }
    if (data.length > 3 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xd8) {
      return "jpg";
    }
    return data.length > 3 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F' ? "gif" : null;
  }
}
