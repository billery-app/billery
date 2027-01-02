package de.billery.template.export;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** An editable A4 text document without template metadata, shared by both office writers. */
public final class OfficeParagraphs {
  private final List<ExportModel.BodyItem> body = new ArrayList<>();

  /** Starts a section. */
  public void heading(String text) {
    add(text, true);
  }

  /** Adds ordinary text, never interpreted as markup or template variables. */
  public void paragraph(String text) {
    add(text, false);
  }

  private void add(String text, boolean heading) {
    ExportModel.RunStyle font =
        new ExportModel.RunStyle(
            "Liberation Sans", heading ? 15 : 11, "202020", heading, false, false);
    ExportModel.ParaStyle style =
        new ExportModel.ParaStyle("left", heading ? 12 : 0, 6, null, null, null, 1.15);
    body.add(new ExportModel.Para(List.of(new ExportModel.Text(text, font)), style));
  }

  /** Writes the accumulated paragraphs using the existing template writers. */
  public byte[] write(String format) throws IOException {
    ExportModel.Doc doc = new ExportModel.Doc(new ExportModel.Page(595, 842, 56, 56, 56, 56), body);
    return "odt".equals(format) ? OdtWriter.write(doc, Map.of()) : DocxWriter.write(doc, Map.of());
  }
}
