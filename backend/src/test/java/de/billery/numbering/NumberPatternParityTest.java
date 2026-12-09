package de.billery.numbering;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * {@link NumberPattern} against {@code number-pattern/cases.json}, the cases the SPA's preview
 * ({@code utils/documents/numberPattern.ts}) is checked against too: same numbers, same refusals
 * (#82).
 */
class NumberPatternParityTest {

  @TestFactory
  Stream<DynamicTest> everyCaseFormatsAndRefusesLikeTheSpa() throws Exception {
    JsonNode cases;
    try (InputStream in = getClass().getResourceAsStream("/number-pattern/cases.json")) {
      cases = new ObjectMapper().readTree(in);
    }
    List<DynamicTest> tests = new ArrayList<>();
    for (JsonNode valid : cases.get("valid")) {
      tests.add(
          DynamicTest.dynamicTest(
              valid.get("pattern").asText(),
              () -> {
                NumberPattern pattern = NumberPattern.parse(valid.get("pattern").asText());
                String prefix = valid.get("prefix").asText();
                String number =
                    pattern.format(
                        prefix,
                        LocalDate.parse(valid.get("date").asText()),
                        valid.get("sequence").asInt());
                assertEquals(valid.get("number").asText(), number);
                assertEquals(valid.get("hasYear").asBoolean(), pattern.hasYear());
                NumberPattern.Match match = pattern.match(prefix, number);
                assertNotNull(match, "reads back what it gave");
                assertEquals(valid.get("sequence").asLong(), match.sequence());
              }));
    }
    for (JsonNode invalid : cases.get("invalid")) {
      tests.add(
          DynamicTest.dynamicTest(
              "refuses '" + invalid.asText() + "'",
              () ->
                  assertThrows(
                      IllegalArgumentException.class,
                      () -> NumberPattern.parse(invalid.asText()))));
    }
    return tests.stream();
  }
}
