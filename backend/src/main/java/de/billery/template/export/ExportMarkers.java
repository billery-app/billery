package de.billery.template.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.data.InvoiceTemplate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prepares a template for the export: its editable text fields are wrapped in markers, so the
 * export can turn them into bookmarks the import reads back, and its {@code {{variables}}} are
 * masked, so the renderer prints the placeholders instead of sample data. Both use characters of
 * Unicode's private use area, which no template text contains and which survive the renderer's
 * escaping; {@link LayoutReader} removes them again.
 */
public final class ExportMarkers {

  /** Starts a field: followed by the bookmark name and {@link #NAME_END}. */
  static final char START = '';

  /** Ends the bookmark name after {@link #START}. */
  static final char NAME_END = '';

  /** Ends a field. */
  static final char END = '';

  /** Stands for {@code {{} while the template is rendered. */
  static final char MASK = '';

  /** Bookmark names: Word allows letters, digits and underscores, at most 40, a letter first. */
  private static final Pattern NAME = Pattern.compile("bly_(\\d{1,3})_([A-Za-z][A-Za-z0-9]{0,30})");

  private static final ObjectMapper JSON = new ObjectMapper();

  private ExportMarkers() {}

  /**
   * The bookmark of a field.
   *
   * @param blockIndex the block's position in page order
   * @param fieldKey the field's key in the block's data
   * @return e.g. {@code bly_3_companyName}
   */
  static String bookmarkName(int blockIndex, String fieldKey) {
    return "bly_" + blockIndex + "_" + fieldKey;
  }

  /**
   * The field a bookmark stands for.
   *
   * @param name a bookmark's name
   * @return {@code "3.companyName"}, or null for any other bookmark
   */
  public static String fieldOf(String name) {
    Matcher m = name == null ? null : NAME.matcher(name);
    return m != null && m.matches() ? m.group(1) + "." + m.group(2) : null;
  }

  /**
   * The template's blocks in page order, as the renderer sorts them ({@code order}, then position).
   *
   * @param blocksJson the stored blocks
   * @return the blocks
   * @throws JsonProcessingException if the JSON is not a list of blocks
   */
  static List<Map<String, Object>> inPageOrder(String blocksJson) throws JsonProcessingException {
    List<Map<String, Object>> blocks =
        new ArrayList<>(
            JSON.readValue(blocksJson == null ? "[]" : blocksJson, new TypeReference<>() {}));
    blocks.sort(
        Comparator.comparingInt(b -> b.get("order") instanceof Number n ? n.intValue() : 0));
    return blocks;
  }

  /**
   * A copy of the template ready to render for the export.
   *
   * @param template the stored template
   * @param textFields per block type, the keys of its text fields (the block registry of the SPA
   *     knows them)
   * @return the copy with marked fields and masked variables, its blocks in page order
   * @throws JsonProcessingException if the stored blocks are not valid JSON
   */
  @SuppressWarnings("unchecked") // block data is a JSON object
  static InvoiceTemplate marked(InvoiceTemplate template, Map<String, List<String>> textFields)
      throws JsonProcessingException {
    List<Map<String, Object>> blocks = inPageOrder(template.getBlocks());
    for (int i = 0; i < blocks.size(); i++) {
      Map<String, Object> block = blocks.get(i);
      if (!(block.get("data") instanceof Map<?, ?> raw)) {
        continue;
      }
      Map<String, Object> data = (Map<String, Object>) raw;
      List<String> fields = textFields.getOrDefault(String.valueOf(block.get("type")), List.of());
      for (Map.Entry<String, Object> entry : data.entrySet()) {
        if (!(entry.getValue() instanceof String value)) {
          continue;
        }
        String masked = maskVariables(value);
        if (fields.contains(entry.getKey())
            && NAME.matcher(bookmarkName(i, entry.getKey())).matches()
            && !value.isBlank()) {
          masked = START + bookmarkName(i, entry.getKey()) + NAME_END + masked + END;
        }
        entry.setValue(masked);
      }
      block.put("order", i);
    }
    InvoiceTemplate copy = new InvoiceTemplate();
    copy.setName(template.getName());
    copy.setDocumentTypeId(template.getDocumentTypeId());
    copy.setCssContent(template.getCssContent());
    copy.setMarginTopMm(template.getMarginTopMm());
    copy.setMarginBottomMm(template.getMarginBottomMm());
    copy.setMarginLeftMm(template.getMarginLeftMm());
    copy.setMarginRightMm(template.getMarginRightMm());
    copy.setBlocks(JSON.writeValueAsString(blocks));
    return copy;
  }

  /** {@code {{firma}}} → masked, so the renderer leaves it alone. */
  static String maskVariables(String text) {
    return text.replace("{{", String.valueOf(MASK));
  }
}
