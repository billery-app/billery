package de.billery.tax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.TestMoney;
import de.billery.api.error.BadRequestException;
import de.billery.data.InvoiceItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Line totals and VAT from {@code money-parity/cases.json}, the same cases {@code money.spec.js}
 * runs against the editor's arithmetic (Prüfbericht F4): both sides must give the same cent.
 */
class MoneyParityTest {

  private static final Path CASES = Path.of("src/test/resources/money-parity/cases.json");

  private static JsonNode cases() throws Exception {
    return new ObjectMapper().readTree(Files.readString(CASES));
  }

  static Stream<Arguments> lines() throws Exception {
    List<Arguments> out = new ArrayList<>();
    for (JsonNode line : cases().get("lines")) {
      out.add(
          Arguments.of(
              line.get("quantity").asText(),
              line.get("unitPrice").asText(),
              line.get("total").asText()));
    }
    return out.stream();
  }

  static Stream<Arguments> documents() throws Exception {
    List<Arguments> out = new ArrayList<>();
    for (JsonNode doc : cases().get("documents")) {
      out.add(Arguments.of(doc.get("name").asText(), doc));
    }
    return out.stream();
  }

  @ParameterizedTest(name = "{0} × {1} = {2}")
  @MethodSource("lines")
  void lineTotal(String quantity, String unitPrice, String total) {
    BigDecimal q = InvoiceItem.requireQuantity(new BigDecimal(quantity));
    TestMoney.assertAmount(
        new BigDecimal(total), InvoiceItem.lineTotal(q, cents(new BigDecimal(unitPrice))), 0);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("documents")
  void documentTotals(String name, JsonNode doc) {
    VatBreakdown totals =
        VatCalculator.calculate(
            items(doc.get("items")), TaxTreatment.parse(doc.get("treatment").asText()));
    TestMoney.assertAmount(new BigDecimal(doc.get("net").asText()), totals.net(), 0);
    TestMoney.assertAmount(new BigDecimal(doc.get("tax").asText()), totals.tax(), 0);
    TestMoney.assertAmount(new BigDecimal(doc.get("gross").asText()), totals.gross(), 0);
  }

  /** Items as {@code DocumentService} stores them: price in cents, total computed. */
  private static List<InvoiceItem> items(JsonNode nodes) {
    List<InvoiceItem> items = new ArrayList<>();
    if (nodes == null) {
      return items;
    }
    for (JsonNode node : nodes) {
      String type = node.has("itemType") ? node.get("itemType").asText() : "SERVICE";
      boolean note = "CUSTOM".equals(type);
      BigDecimal quantity = new BigDecimal(node.get("quantity").asText());
      BigDecimal price = note ? BigDecimal.ZERO : cents(decimal(node, "unitPrice"));
      BigDecimal total = note ? BigDecimal.ZERO : InvoiceItem.lineTotal(quantity, price);
      InvoiceItem item = new InvoiceItem(0, 0, type, 0, quantity, price, total);
      item.setTaxRatePercent(decimal(node, "taxRate"));
      item.setChildren(items(node.get("children")));
      items.add(item);
    }
    return items;
  }

  /** The server rounds a unit price to cents before the line total (DocumentService). */
  private static BigDecimal cents(BigDecimal price) {
    return price.setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal decimal(JsonNode node, String field) {
    return new BigDecimal(node.get(field).asText());
  }

  @Test
  void aQuantityIsKeptAsEnteredUpToFourDecimals() {
    assertEquals(new BigDecimal("0.1250"), InvoiceItem.requireQuantity(new BigDecimal("0.125")));
    assertEquals(
        new BigDecimal("99999999.9999"),
        InvoiceItem.requireQuantity(new BigDecimal("99999999.9999")));
    assertEquals(new BigDecimal("2.0000"), InvoiceItem.requireQuantity(new BigDecimal("2.00000")));
    for (String refused : List.of("0.00001", "-1", "100000000")) {
      BadRequestException e =
          assertThrows(
              BadRequestException.class,
              () -> InvoiceItem.requireQuantity(new BigDecimal(refused)));
      assertEquals("request.quantityInvalid", e.userMessage().code().code());
    }
  }
}
