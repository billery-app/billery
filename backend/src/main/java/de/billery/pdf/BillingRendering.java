package de.billery.pdf;

import de.billery.data.Invoice;
import java.util.List;
import java.util.Map;

/** Place the mandatory full-width settlement just before totals, even on custom templates. */
final class BillingRendering {
  private BillingRendering() {}

  static void insertStatement(
      Invoice invoice,
      List<Map<String, Object>> blocks,
      List<String> rendered,
      List<Boolean> halfWidth) {
    if (invoice.getBilling() != null) {
      int index = 0;

      while (index < blocks.size() && !"totals".equals(blocks.get(index).get("type"))) {
        index++;
      }
      StringBuilder html = new StringBuilder();
      // Keep each heading together with its tax lines when a long settlement spans pages.
      for (String section : invoice.getBilling().statement().split("\n\n")) {
        String[] parts = TemplateVariables.escapeHtml(section).split("\n", 2);
        html.append("<div style='font-size:10pt;margin:6pt 0;page-break-inside:avoid'><strong>")
            .append(parts[0])
            .append("</strong>");
        if (parts.length == 2) {
          html.append("<br/>").append(parts[1].replace("\n", "<br/>"));
        }
        html.append("</div>");
      }
      rendered.add(index, html.toString());
      halfWidth.add(index, false);
    }
  }
}
