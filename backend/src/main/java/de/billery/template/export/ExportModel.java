package de.billery.template.export;

import java.util.List;

/**
 * A template as a word processor sees it: paragraphs with styled runs, tables, images and the named
 * ranges of the editable fields. {@link LayoutReader} builds it from the laid-out XHTML of the PDF
 * preview; {@link DocxWriter} and {@link OdtWriter} write it. Lengths are in points, colours as
 * {@code rrggbb} without {@code #} (null: none).
 */
public interface ExportModel {

  /**
   * The character formatting of a run.
   *
   * @param font the font family
   * @param sizePt the size
   * @param color the colour
   * @param bold bold
   * @param italic italic
   * @param caps shown in capitals (the text keeps its case, so an edit keeps it too)
   */
  record RunStyle(
      String font, double sizePt, String color, boolean bold, boolean italic, boolean caps) {}

  /** Something inside a paragraph. */
  sealed interface Inline permits Text, Break, Image, MarkStart, MarkEnd {}

  /**
   * Text.
   *
   * @param text the text, {@code {{variables}}} as they are
   * @param style its formatting
   */
  record Text(String text, RunStyle style) implements Inline {}

  /** A line break inside the paragraph. */
  record Break() implements Inline {}

  /**
   * A picture (a logo).
   *
   * @param data the file's bytes
   * @param extension {@code png}, {@code jpg} or {@code gif}
   * @param widthPt the width on the page
   * @param heightPt the height on the page
   */
  record Image(byte[] data, String extension, double widthPt, double heightPt) implements Inline {}

  /**
   * Where an editable field starts: a bookmark of that name.
   *
   * @param name the bookmark's name ({@link ExportMarkers#bookmarkName})
   */
  record MarkStart(String name) implements Inline {}

  /**
   * Where an editable field ends.
   *
   * @param name the bookmark's name
   */
  record MarkEnd(String name) implements Inline {}

  /**
   * A line of a border.
   *
   * @param widthPt its width
   * @param color its colour
   */
  record Border(double widthPt, String color) {}

  /**
   * The formatting of a paragraph.
   *
   * @param align {@code left}, {@code center}, {@code right} or {@code justify}
   * @param spaceBeforePt space above
   * @param spaceAfterPt space below
   * @param shading background colour
   * @param top border above, or null
   * @param bottom border below, or null
   * @param lineFactor line height as a multiple of the font size (1.5 for CSS 1.5)
   */
  record ParaStyle(
      String align,
      double spaceBeforePt,
      double spaceAfterPt,
      String shading,
      Border top,
      Border bottom,
      double lineFactor) {}

  /** A block of the page: a paragraph or a table. */
  sealed interface BodyItem permits Para, Table {}

  /**
   * A paragraph.
   *
   * @param inlines its content
   * @param style its formatting
   */
  record Para(List<Inline> inlines, ParaStyle style) implements BodyItem {}

  /**
   * A table cell.
   *
   * @param content paragraphs and nested tables
   * @param widthPt its width
   * @param shading background colour
   * @param paddingPt inner space on every side
   * @param top border above, or null
   * @param bottom border below, or null
   * @param verticalAlign {@code top}, {@code middle} or {@code bottom}
   */
  record Cell(
      List<BodyItem> content,
      double widthPt,
      String shading,
      double paddingPt,
      Border top,
      Border bottom,
      String verticalAlign) {}

  /**
   * A table.
   *
   * @param rows the rows, each a list of cells
   * @param widthPt its width
   * @param align {@code left}, {@code center} or {@code right} on the page
   */
  record Table(List<List<Cell>> rows, double widthPt, String align) implements BodyItem {}

  /**
   * The page.
   *
   * @param widthPt paper width
   * @param heightPt paper height
   * @param marginTopPt top margin
   * @param marginRightPt right margin
   * @param marginBottomPt bottom margin
   * @param marginLeftPt left margin
   */
  record Page(
      double widthPt,
      double heightPt,
      double marginTopPt,
      double marginRightPt,
      double marginBottomPt,
      double marginLeftPt) {}

  /**
   * The whole document.
   *
   * @param page paper and margins
   * @param body the content in reading order
   */
  record Doc(Page page, List<BodyItem> body) {}
}
