package de.billery.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.error.ApiException;
import de.billery.catalog.CatalogPriceAdjustment.Rounding;
import de.billery.data.Article;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Raising catalog prices by a percentage: preview first, then all prices or none. */
@TestDatabase
class CatalogPriceAdjustmentTest {

  private CatalogPriceAdjustment adjustment;
  private int cable;
  private int hour;

  @BeforeEach
  void data() {
    adjustment =
        new CatalogPriceAdjustment(
            TestWiring.articleRepository(),
            TestWiring.serviceRepository(),
            TestWiring.transactions());
    cable =
        TestWiring.articleRepository()
            .save(
                new Article("Kabel", new BigDecimal("6.00"), new BigDecimal("10.00"), "m", "", ""))
            .getId();
    hour =
        TestWiring.serviceRepository()
            .save(new Service(0, "Arbeitsstunde", 0, "", new BigDecimal("75.00"), "h", ""))
            .getId();
  }

  private BigDecimal articlePrice() {
    return TestWiring.articleRepository().findById(cable).getSalesValue();
  }

  private BigDecimal servicePrice() {
    return TestWiring.serviceRepository().findById(hour).getPrice();
  }

  @Test
  void thePreviewShowsTheNewPricesAndStoresNothing() {
    CatalogPriceAdjustment.Result preview =
        adjustment.adjust(List.of(cable), List.of(hour), new BigDecimal("3"), null, false);

    assertFalse(preview.applied());
    TestMoney.assertAmount(10.30, preview.articles().get(0).after(), 0);
    TestMoney.assertAmount(77.25, preview.services().get(0).after(), 0);
    TestMoney.assertAmount(10.00, articlePrice(), 0);
    TestMoney.assertAmount(75.00, servicePrice(), 0);
  }

  @Test
  void applyingStoresTheRoundedSalesPricesAndKeepsThePurchasePrice() {
    CatalogPriceAdjustment.Result result =
        adjustment.adjust(
            List.of(cable), List.of(hour), new BigDecimal("3"), Rounding.HALF_EURO, true);

    assertTrue(result.applied());
    TestMoney.assertAmount(10.50, articlePrice(), 0); // 10.30 → 10.50
    TestMoney.assertAmount(77.50, servicePrice(), 0); // 77.25 → 77.50
    TestMoney.assertAmount(
        6.00, TestWiring.articleRepository().findById(cable).getPurchaseValue(), 0);
  }

  @Test
  void roundingStepsAndALowering() {
    assertEquals(
        new BigDecimal("77.00"),
        adjustment
            .adjust(null, List.of(hour), new BigDecimal("3"), Rounding.EURO, false)
            .services()
            .get(0)
            .after());
    assertEquals(
        new BigDecimal("67.50"),
        adjustment
            .adjust(null, List.of(hour), new BigDecimal("-10"), Rounding.TEN_CENTS, false)
            .services()
            .get(0)
            .after());
  }

  @Test
  void aWrongRequestChangesNothing() {
    assertEquals(
        400,
        assertThrows(
                ApiException.class,
                () -> adjustment.adjust(List.of(cable), null, new BigDecimal("101"), null, true))
            .status()
            .value());
    assertEquals(
        400,
        assertThrows(
                ApiException.class,
                () -> adjustment.adjust(List.of(), List.of(), new BigDecimal("3"), null, true))
            .status()
            .value());
    // one unknown id: nothing is stored, also not the known one
    assertEquals(
        404,
        assertThrows(
                ApiException.class,
                () ->
                    adjustment.adjust(
                        List.of(cable, 999_999), List.of(hour), new BigDecimal("3"), null, true))
            .status()
            .value());
    TestMoney.assertAmount(10.00, articlePrice(), 0);
    TestMoney.assertAmount(75.00, servicePrice(), 0);
  }
}
