package de.billery.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** {@link TemplateBasedPdfGenerator#fixSelfClosingTags}: XHTML void elements for Flying Saucer. */
class SelfClosingTagsTest {

  @Test
  void closesBreaksRulesAndImagesOnce() {
    assertEquals("a<br/>b<hr/>", XhtmlToPdf.fixSelfClosingTags("a<br>b<hr>"));
    assertEquals(
        "<img src=\"logo.png\" alt=\"Logo\"/>",
        XhtmlToPdf.fixSelfClosingTags("<img src=\"logo.png\" alt=\"Logo\">"));
    assertEquals(
        "<img src=\"a\"/><img src=\"b\" />",
        XhtmlToPdf.fixSelfClosingTags("<img src=\"a\"/><img src=\"b\" />"),
        "an image that is already closed stays as it is");
    assertEquals("<br/>", XhtmlToPdf.fixSelfClosingTags("<br/>"));
    assertNull(XhtmlToPdf.fixSelfClosingTags(null));
  }

  @Test
  void manyUnclosedImageTagsDoNotBacktrack() {
    String hostile = "<img=".repeat(20_000) + "/";
    assertTimeoutPreemptively(Duration.ofSeconds(2), () -> XhtmlToPdf.fixSelfClosingTags(hostile));
  }
}
