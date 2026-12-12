package de.billery.template.export;

import de.billery.template.export.ExportModel.BodyItem;
import de.billery.template.export.ExportModel.Border;
import de.billery.template.export.ExportModel.Cell;
import de.billery.template.export.ExportModel.Doc;
import de.billery.template.export.ExportModel.Image;
import de.billery.template.export.ExportModel.Inline;
import de.billery.template.export.ExportModel.Para;
import de.billery.template.export.ExportModel.ParaStyle;
import de.billery.template.export.ExportModel.RunStyle;
import de.billery.template.export.ExportModel.Table;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBookmark;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPBdr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGrid;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJcTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STVerticalJc;

/**
 * Writes an {@link ExportModel} as DOCX (Apache POI): one paragraph per paragraph, direct
 * formatting on runs and paragraphs, tables with fixed widths and no grid lines except the borders
 * the template draws, the logo as an inline picture, every editable field as a bookmark, and the
 * template data as custom document properties ({@link TemplateProperties}).
 */
final class DocxWriter {

  private static final Logger LOG = Logger.getLogger(DocxWriter.class.getName());

  private final XWPFDocument doc = new XWPFDocument();
  private long bookmarkId;
  private final Map<String, BigInteger> openMarks = new java.util.HashMap<>();

  private DocxWriter() {}

  /**
   * Writes the document.
   *
   * @param model the content
   * @param properties name → value, stored as custom properties
   * @return the DOCX bytes
   * @throws IOException if writing fails
   */
  static byte[] write(Doc model, Map<String, String> properties) throws IOException {
    DocxWriter writer = new DocxWriter();
    writer.items(model.body(), writer.doc::createParagraph, writer::bodyTable);
    writer.page(model.page());
    properties.forEach(
        (name, value) -> writer.doc.getProperties().getCustomProperties().addProperty(name, value));
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      writer.doc.write(out);
      writer.doc.close();
      return out.toByteArray();
    }
  }

  private void items(
      List<BodyItem> items, Supplier<XWPFParagraph> newPara, Supplier<CTTbl> newTable) {
    BodyItem previous = null;
    for (BodyItem item : items) {
      if (item instanceof Para para) {
        paragraph(newPara.get(), para);
      } else if (item instanceof Table table) {
        if (previous instanceof Table) {
          // two adjacent tables merge into one in Word and LibreOffice
          spacer(newPara.get());
        }
        table(newTable.get(), table);
      }
      previous = item;
    }
  }

  /** An empty paragraph of 1 pt that keeps two tables apart. */
  private static void spacer(XWPFParagraph p) {
    p.setSpacingBefore(0);
    p.setSpacingAfter(0);
    p.setSpacingBetween(1, org.apache.poi.xwpf.usermodel.LineSpacingRule.AUTO);
    p.createRun().setFontSize(1);
  }

  private CTTbl bodyTable() {
    return doc.getDocument().getBody().addNewTbl();
  }

  private void paragraph(XWPFParagraph p, Para para) {
    ParaStyle s = para.style();
    p.setAlignment(
        switch (s.align()) {
          case "right" -> ParagraphAlignment.RIGHT;
          case "center" -> ParagraphAlignment.CENTER;
          case "justify" -> ParagraphAlignment.BOTH;
          default -> ParagraphAlignment.LEFT;
        });
    p.setSpacingBefore((int) Math.round(s.spaceBeforePt() * 20));
    p.setSpacingAfter((int) Math.round(s.spaceAfterPt() * 20));
    p.setSpacingBetween(s.lineFactor(), org.apache.poi.xwpf.usermodel.LineSpacingRule.AUTO);
    CTPPr ppr = p.getCTP().isSetPPr() ? p.getCTP().getPPr() : p.getCTP().addNewPPr();
    if (s.shading() != null) {
      CTShd shd = ppr.addNewShd();
      shd.setVal(STShd.CLEAR);
      shd.setFill(s.shading());
    }
    if (s.top() != null || s.bottom() != null) {
      CTPBdr borders = ppr.addNewPBdr();
      if (s.top() != null) {
        border(borders.addNewTop(), s.top());
      }
      if (s.bottom() != null) {
        border(borders.addNewBottom(), s.bottom());
      }
    }
    for (Inline inline : para.inlines()) {
      inline(p, inline);
    }
  }

  private void inline(XWPFParagraph p, Inline inline) {
    switch (inline) {
      case ExportModel.Text t -> style(p.createRun(), t.style()).setText(t.text());
      case ExportModel.Break b -> p.createRun().addBreak();
      case Image image -> picture(p.createRun(), image);
      case ExportModel.MarkStart start -> {
        BigInteger id = BigInteger.valueOf(bookmarkId);
        bookmarkId++;
        CTBookmark mark = p.getCTP().addNewBookmarkStart();
        mark.setId(id);
        mark.setName(start.name());
        openMarks.put(start.name(), id);
      }
      case ExportModel.MarkEnd end -> {
        BigInteger id = openMarks.remove(end.name());
        if (id != null) {
          p.getCTP().addNewBookmarkEnd().setId(id);
        }
      }
    }
  }

  private static XWPFRun style(XWPFRun run, RunStyle s) {
    if (s.font() != null) {
      run.setFontFamily(s.font());
    }
    run.setFontSize(s.sizePt());
    run.setColor(s.color());
    run.setBold(s.bold());
    run.setItalic(s.italic());
    run.setCapitalized(s.caps());
    return run;
  }

  private static void picture(XWPFRun run, Image image) {
    int type =
        switch (image.extension()) {
          case "jpg" -> XWPFDocument.PICTURE_TYPE_JPEG;
          case "gif" -> XWPFDocument.PICTURE_TYPE_GIF;
          default -> XWPFDocument.PICTURE_TYPE_PNG;
        };
    try {
      run.addPicture(
          new ByteArrayInputStream(image.data()),
          type,
          "logo." + image.extension(),
          Units.toEMU(image.widthPt()),
          Units.toEMU(image.heightPt()));
    } catch (Exception e) {
      // an unreadable picture is left out, as the PDF would show none either
      LOG.log(Level.FINE, "Logo left out of the DOCX", e);
    }
  }

  private void table(CTTbl ct, Table table) {
    CTTblPr pr = ct.addNewTblPr();
    CTTblWidth width = pr.addNewTblW();
    width.setType(STTblWidth.DXA);
    width.setW(BigInteger.valueOf(Math.round(table.widthPt() * 20)));
    pr.addNewTblLayout()
        .setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType.FIXED);
    if ("right".equals(table.align())) {
      pr.addNewJc().setVal(STJcTable.RIGHT);
    }
    CTTblBorders none = pr.addNewTblBorders();
    for (CTBorder b :
        List.of(
            none.addNewTop(),
            none.addNewBottom(),
            none.addNewLeft(),
            none.addNewRight(),
            none.addNewInsideH(),
            none.addNewInsideV())) {
      b.setVal(STBorder.NONE);
    }
    // Word and LibreOffice size the columns of a fixed table by its grid
    int columns = table.rows().stream().mapToInt(List::size).max().orElse(1);
    List<Cell> widest =
        table.rows().stream().filter(r -> r.size() == columns).findFirst().orElse(List.of());
    CTTblGrid grid = ct.addNewTblGrid();
    for (int c = 0; c < columns; c++) {
      double w = c < widest.size() ? widest.get(c).widthPt() : table.widthPt() / columns;
      grid.addNewGridCol().setW(BigInteger.valueOf(Math.round(w * 20)));
    }
    for (List<Cell> row : table.rows()) {
      CTRow tr = ct.addNewTr();
      java.util.stream.IntStream.range(0, row.size()).forEach(c -> tr.addNewTc());
    }
    XWPFTable wrapped = new XWPFTable(ct, doc);
    for (int r = 0; r < table.rows().size(); r++) {
      List<Cell> row = table.rows().get(r);
      for (int c = 0; c < row.size(); c++) {
        cell(wrapped.getRow(r).getCell(c), row.get(c));
      }
    }
  }

  private void cell(XWPFTableCell cell, Cell model) {
    CTTc tc = cell.getCTTc();
    CTTcPr pr = tc.isSetTcPr() ? tc.getTcPr() : tc.addNewTcPr();
    CTTblWidth w = pr.addNewTcW();
    w.setType(STTblWidth.DXA);
    w.setW(BigInteger.valueOf(Math.round(model.widthPt() * 20)));
    if (model.shading() != null) {
      cell.setColor(model.shading());
    }
    long pad = Math.round(model.paddingPt() * 20);
    CTTcMar mar = pr.addNewTcMar();
    for (CTTblWidth side :
        List.of(mar.addNewTop(), mar.addNewBottom(), mar.addNewLeft(), mar.addNewRight())) {
      side.setType(STTblWidth.DXA);
      side.setW(BigInteger.valueOf(pad));
    }
    if (model.top() != null || model.bottom() != null) {
      CTTcBorders borders = pr.addNewTcBorders();
      if (model.top() != null) {
        border(borders.addNewTop(), model.top());
      }
      if (model.bottom() != null) {
        border(borders.addNewBottom(), model.bottom());
      }
    }
    pr.addNewVAlign()
        .setVal(
            switch (model.verticalAlign()) {
              case "middle" -> STVerticalJc.CENTER;
              case "bottom" -> STVerticalJc.BOTTOM;
              default -> STVerticalJc.TOP;
            });
    // POI gives a new cell an empty paragraph; the content brings its own, and Word needs one at
    // the end of a cell, which a table as last item does not provide
    while (!cell.getParagraphs().isEmpty()) {
      cell.removeParagraph(0);
    }
    items(model.content(), cell::addParagraph, tc::addNewTbl);
    if (tc.sizeOfPArray() == 0
        || model.content().get(model.content().size() - 1) instanceof Table) {
      cell.addParagraph();
    }
  }

  private static void border(CTBorder border, Border model) {
    border.setVal(STBorder.SINGLE);
    border.setSz(BigInteger.valueOf(Math.max(2, Math.round(model.widthPt() * 8))));
    border.setColor(model.color());
    border.setSpace(BigInteger.valueOf(4));
  }

  private void page(ExportModel.Page page) {
    CTSectPr sect = doc.getDocument().getBody().addNewSectPr();
    CTPageSz size = sect.addNewPgSz();
    size.setW(BigInteger.valueOf(Math.round(page.widthPt() * 20)));
    size.setH(BigInteger.valueOf(Math.round(page.heightPt() * 20)));
    CTPageMar mar = sect.addNewPgMar();
    mar.setTop(BigInteger.valueOf(Math.round(page.marginTopPt() * 20)));
    mar.setBottom(BigInteger.valueOf(Math.round(page.marginBottomPt() * 20)));
    mar.setLeft(BigInteger.valueOf(Math.round(page.marginLeftPt() * 20)));
    mar.setRight(BigInteger.valueOf(Math.round(page.marginRightPt() * 20)));
  }
}
