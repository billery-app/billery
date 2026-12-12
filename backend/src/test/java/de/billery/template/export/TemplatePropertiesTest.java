package de.billery.template.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The template data in custom properties, and the names of the field bookmarks. */
class TemplatePropertiesTest {

  @Test
  void longValuesAreSplitIntoPartsWordAcceptsAndJoinedAgain() {
    String blocks = "[" + "x".repeat(1000) + "äöü\"]";
    Map<String, String> written =
        TemplateProperties.write(
            new TemplateProperties.Stored(3, new int[] {10, 20, 30, 40}, "h1{color:red}", blocks));

    assertTrue(written.values().stream().allMatch(v -> v.length() <= 255), "Word's limit");
    TemplateProperties.Stored read = TemplateProperties.read(written);
    assertEquals(blocks, read.blocks());
    assertEquals("h1{color:red}", read.cssContent());
    assertEquals(3, read.documentTypeId());
    assertArrayEquals(new int[] {10, 20, 30, 40}, read.margins());
  }

  @Test
  void anotherFormatVersionOrBrokenNumbersAreNoTemplate() {
    Map<String, String> written =
        new HashMap<>(
            TemplateProperties.write(
                new TemplateProperties.Stored(1, new int[] {20, 20, 20, 20}, "", "[]")));

    Map<String, String> future = new HashMap<>(written);
    future.put(TemplateProperties.FORMAT, "2");
    assertNull(TemplateProperties.read(future));

    Map<String, String> broken = new HashMap<>(written);
    broken.put("Billery-Raender", "a,b");
    assertNull(TemplateProperties.read(broken));

    Map<String, String> huge = new HashMap<>(written);
    huge.put("Billery-Raender", "999,0,0,0");
    assertEquals(100, TemplateProperties.read(huge).margins()[0], "margins are capped");
  }

  @Test
  void onlyBillerysBookmarksNameAField() {
    assertEquals(
        "3.companyName", ExportMarkers.fieldOf(ExportMarkers.bookmarkName(3, "companyName")));
    assertTrue(ExportMarkers.bookmarkName(999, "a".repeat(31)).length() <= 40, "Word's limit");
    assertNull(ExportMarkers.fieldOf("_GoBack"));
    assertNull(ExportMarkers.fieldOf("bly_x_name"));
    assertNull(ExportMarkers.fieldOf(null));
  }
}
