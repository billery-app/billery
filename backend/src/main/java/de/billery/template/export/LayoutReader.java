package de.billery.template.export;

import de.billery.template.export.ExportModel.BodyItem;
import de.billery.template.export.ExportModel.Cell;
import de.billery.template.export.ExportModel.Doc;
import de.billery.template.export.ExportModel.Page;
import de.billery.template.export.ExportModel.Table;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xhtmlrenderer.css.style.CssContext;
import org.xhtmlrenderer.newtable.TableBox;
import org.xhtmlrenderer.newtable.TableCellBox;
import org.xhtmlrenderer.pdf.ITextFontContext;
import org.xhtmlrenderer.pdf.ITextRenderer;
import org.xhtmlrenderer.render.BlockBox;
import org.xhtmlrenderer.render.Box;
import org.xhtmlrenderer.render.InlineLayoutBox;

/**
 * Reads the laid-out XHTML of a template into an {@link ExportModel}: the DOM gives the order and
 * the text, Flying Saucer's boxes the computed styles and widths, so the export looks like the PDF
 * without a CSS engine of its own. Blocks become paragraphs (their margins the space around them),
 * tables tables, line breaks and images stay what they are; elements without a box are hidden and
 * left out. The private-use markers of {@link ExportMarkers} become bookmarks.
 */
final class LayoutReader {

  /** A4 in points. */
  static final double A4_WIDTH = 595.28;

  static final double A4_HEIGHT = 841.89;

  /** Flying Saucer's units per point. */
  static final float DOTS_PER_POINT = ITextRenderer.DEFAULT_DOTS_PER_POINT;

  private final Map<Element, Box> boxes = new HashMap<>();
  private final CssContext css;
  private final Inlines inlines;

  private LayoutReader(ITextRenderer renderer, Inlines.ImageSource images) {
    this.css = renderer.getSharedContext().newLayoutContextInstance(new ITextFontContext());
    this.inlines = new Inlines(images, css);
    collect(renderer.getRootBox());
  }

  /**
   * Reads a layout.
   *
   * @param renderer the renderer after layout
   * @param page paper and margins of the template
   * @param images reads the logos the template shows
   * @return the document
   */
  static Doc read(ITextRenderer renderer, Inlines.ImageSource images) {
    LayoutReader reader = new LayoutReader(renderer, images);
    Element body = (Element) renderer.getDocument().getElementsByTagName("body").item(0);
    Page page = reader.page(renderer);
    TextFlow flow = new TextFlow(reader.inlines, reader.css);
    reader.block(body, flow, null);
    flow.flush();
    return new Doc(page, flow.items);
  }

  /**
   * A4 with the margins of the PDF: Flying Saucer's page margin plus the template's margins, which
   * the renderer sets as padding of the {@code invoice-box}; the right margin keeps the content as
   * wide as in the layout, so every table fits as it does in the PDF.
   */
  private Page page(ITextRenderer renderer) {
    Styles.Rect pageMargin =
        Styles.rect(renderer.getRootBox().getLayer().getPages().get(0).getMargin(css));
    Box content = null;
    for (Map.Entry<Element, Box> e : boxes.entrySet()) {
      if (e.getKey().getAttribute("class").contains("invoice-box")) {
        content = e.getValue();
      }
    }
    Styles.Rect padding =
        content == null ? new Styles.Rect(0, 0, 0, 0) : Styles.rect(content.getPadding(css));
    double width =
        content == null ? A4_WIDTH - 2 * 56.7 : content.getContentWidth() / DOTS_PER_POINT;
    double left = pageMargin.left() + padding.left();
    return new Page(
        A4_WIDTH,
        A4_HEIGHT,
        pageMargin.top() + padding.top(),
        Math.max(0, A4_WIDTH - left - width),
        pageMargin.bottom() + padding.bottom(),
        left);
  }

  /** The first box of every element; inline elements have one per line, the first will do. */
  private void collect(Box box) {
    if (box == null) {
      return;
    }
    if (box.getElement() != null) {
      boxes.putIfAbsent(box.getElement(), box);
    }
    for (int i = 0; i < box.getChildCount(); i++) {
      collect(box.getChild(i));
    }
    if (box instanceof InlineLayoutBox inline) {
      for (Object child : inline.getInlineChildren()) {
        if (child instanceof Box b) {
          collect(b);
        }
      }
    }
  }

  /**
   * A block element: its children go into paragraphs and tables, its margins around them.
   *
   * @param shading the background inherited from an enclosing block
   */
  private void block(Element element, TextFlow flow, String shading) {
    Box box = boxes.get(element);
    String background = shading;
    if (box != null) {
      flow.flush();
      Styles.Rect margin = Styles.rect(box.getMargin(css));
      flow.pendingBefore += margin.top();
      String own = Styles.color(box.getStyle().getBackgroundColor());
      background = own != null ? own : shading;
      flow.pendingTop = Optional.ofNullable(Styles.border(box, css, true));
    }
    int before = flow.items.size();
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() == Node.TEXT_NODE) {
        inlines.text(child.getNodeValue(), styleOf(element), flow.para(element, boxes, background));
      } else if (child instanceof Element el) {
        content(el, element, flow, background);
      }
    }
    flow.flush();
    if (box != null) {
      Styles.Rect margin = Styles.rect(box.getMargin(css));
      flow.closeBlock(before, margin.bottom(), Styles.border(box, css, false));
    }
  }

  private void content(Element el, Element parent, TextFlow flow, String background) {
    Box box = boxes.get(el);
    String tag = el.getTagName().toLowerCase(java.util.Locale.ROOT);
    if ("br".equals(tag)) {
      flow.para(parent, boxes, background).add(new ExportModel.Break());
    } else if ("img".equals(tag)) {
      inlines.image(el, box, flow.para(parent, boxes, background));
    } else if (box instanceof TableBox) {
      flow.flush();
      flow.items.add(table(el, (TableBox) box));
    } else if (box instanceof BlockBox && !(box instanceof InlineLayoutBox)) {
      block(el, flow, background);
    } else if (box != null) {
      // an element without a box is hidden (display: none)
      inline(el, flow, parent, background);
    }
  }

  private void inline(Element element, TextFlow flow, Element block, String background) {
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() == Node.TEXT_NODE) {
        inlines.text(child.getNodeValue(), styleOf(element), flow.para(block, boxes, background));
      } else if (child instanceof Element el) {
        content(el, block, flow, background);
      }
    }
  }

  private Table table(Element element, TableBox box) {
    List<List<Cell>> rows = new ArrayList<>();
    rows(element, rows);
    // a table with auto margins (the totals) is as wide as its box; its content is narrower
    double width = box.getContentWidth() / DOTS_PER_POINT;
    Styles.Rect margin = Styles.rect(box.getMargin(css));
    String align = "left";
    if (margin.left() > 2) {
      align = margin.right() > 2 ? "center" : "right";
    }
    return new Table(rows, width, align);
  }

  /** The rows of a table, through {@code thead} and {@code tbody}, not into nested tables. */
  private void rows(Element element, List<List<Cell>> rows) {
    for (Node n = element.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (!(n instanceof Element el)) {
        continue;
      }
      String tag = el.getTagName().toLowerCase(java.util.Locale.ROOT);
      if ("tr".equals(tag)) {
        List<Cell> cells = new ArrayList<>();
        for (Node c = el.getFirstChild(); c != null; c = c.getNextSibling()) {
          if (c instanceof Element cell && boxes.get(cell) instanceof TableCellBox cellBox) {
            cells.add(cell(cell, cellBox));
          }
        }
        if (!cells.isEmpty()) {
          rows.add(cells);
        }
      } else if (!"table".equals(tag)) {
        rows(el, rows);
      }
    }
  }

  private Cell cell(Element element, TableCellBox box) {
    TextFlow flow = new TextFlow(inlines, css);
    String shading = Styles.color(box.getStyle().getBackgroundColor());
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() == Node.TEXT_NODE) {
        inlines.text(child.getNodeValue(), styleOf(element), flow.para(element, boxes, null));
      } else if (child instanceof Element el) {
        content(el, element, flow, null);
      }
    }
    flow.flush();
    List<BodyItem> content = flow.items.isEmpty() ? List.of(TextFlow.emptyPara()) : flow.items;
    return new Cell(
        content,
        box.getWidth() / DOTS_PER_POINT,
        shading,
        Styles.rect(box.getPadding(css)).top(),
        Styles.border(box, css, true),
        Styles.border(box, css, false),
        Styles.verticalAlign(box.getStyle()));
  }

  /** The computed style of an element, or of the nearest ancestor that has a box. */
  private org.xhtmlrenderer.css.style.CalculatedStyle styleOf(Element element) {
    for (Node n = element; n instanceof Element e; n = n.getParentNode()) {
      Box box = boxes.get(e);
      if (box != null) {
        return box.getStyle();
      }
    }
    return null;
  }
}
