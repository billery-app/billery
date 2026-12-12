package de.billery.template.export;

import de.billery.template.export.ExportModel.BodyItem;
import de.billery.template.export.ExportModel.Border;
import de.billery.template.export.ExportModel.Inline;
import de.billery.template.export.ExportModel.Para;
import de.billery.template.export.ExportModel.ParaStyle;
import de.billery.template.export.ExportModel.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xhtmlrenderer.css.style.CssContext;
import org.xhtmlrenderer.render.Box;

/**
 * The paragraphs and tables of one container (the page or a table cell) while {@link LayoutReader}
 * walks it: the paragraph being filled, and the space and border an enclosing block left for the
 * next one.
 */
final class TextFlow {

  final List<BodyItem> items = new ArrayList<>();

  /** Space a block's top margin asks for before its first paragraph. */
  double pendingBefore;

  /** A block's top border, for its first paragraph. */
  Optional<Border> pendingTop = Optional.empty();

  private final Inlines inlines;
  private final CssContext css;
  private List<Inline> current = new ArrayList<>();
  private ParaStyle currentStyle;
  private boolean open;

  TextFlow(Inlines inlines, CssContext css) {
    this.inlines = inlines;
    this.css = css;
  }

  /**
   * The paragraph to add to: the open one, or a new one formatted like its block.
   *
   * @param block the block element the content belongs to (alignment)
   * @param boxes the boxes of the elements
   * @param shading the block's background
   * @return the paragraph's content
   */
  List<Inline> para(Element block, Map<Element, Box> boxes, String shading) {
    if (!open) {
      open = true;
      current = new ArrayList<>();
      org.xhtmlrenderer.css.style.CalculatedStyle style = styleOf(block, boxes);
      currentStyle =
          new ParaStyle(
              Styles.align(style),
              pendingBefore,
              0,
              shading,
              pendingTop.orElse(null),
              null,
              Styles.lineFactor(style, css));
      pendingBefore = 0;
      pendingTop = Optional.empty();
    }
    return current;
  }

  /** Closes the open paragraph; one with nothing visible only passes its space on. */
  void flush() {
    if (!open) {
      return;
    }
    open = false;
    trimEnd(current);
    if (inlines.visible(current) || hasMarks(current)) {
      items.add(new Para(current, currentStyle));
    } else {
      pendingBefore += currentStyle.spaceBeforePt();
    }
  }

  /**
   * Ends a block: its bottom margin and border go to its last paragraph, or on to the next one.
   *
   * @param firstItem how many items there were when the block started
   * @param marginBottom the block's bottom margin
   * @param bottom its bottom border, or null
   */
  void closeBlock(int firstItem, double marginBottom, Border bottom) {
    if (items.size() > firstItem && items.get(items.size() - 1) instanceof Para last) {
      ParaStyle s = last.style();
      items.set(
          items.size() - 1,
          new Para(
              last.inlines(),
              new ParaStyle(
                  s.align(),
                  s.spaceBeforePt(),
                  s.spaceAfterPt() + marginBottom,
                  s.shading(),
                  s.top(),
                  bottom != null ? bottom : s.bottom(),
                  s.lineFactor())));
    } else {
      pendingBefore += marginBottom;
    }
  }

  /** A paragraph with nothing in it, for an empty table cell. */
  static Para emptyPara() {
    return new Para(List.of(), new ParaStyle("left", 0, 0, null, null, null, 1));
  }

  private static boolean hasMarks(List<Inline> inlines) {
    return inlines.stream()
        .anyMatch(i -> i instanceof ExportModel.MarkStart || i instanceof ExportModel.MarkEnd);
  }

  private static void trimEnd(List<Inline> inlines) {
    for (int i = inlines.size() - 1; i >= 0; i--) {
      if (inlines.get(i) instanceof Text t) {
        String trimmed = t.text().stripTrailing();
        inlines.set(i, new Text(trimmed, t.style()));
        if (!trimmed.isEmpty()) {
          return;
        }
      } else if (!(inlines.get(i) instanceof ExportModel.MarkEnd)) {
        return;
      }
    }
  }

  private static org.xhtmlrenderer.css.style.CalculatedStyle styleOf(
      Element element, Map<Element, Box> boxes) {
    for (Node n = element; n instanceof Element e; n = n.getParentNode()) {
      Box box = boxes.get(e);
      if (box != null) {
        return box.getStyle();
      }
    }
    return null;
  }
}
