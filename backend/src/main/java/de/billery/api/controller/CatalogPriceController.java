package de.billery.api.controller;

import de.billery.catalog.CatalogPriceAdjustment;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /api/catalog/price-adjustment}: raises or lowers the sales prices of selected
 * articles and services by a percentage ({@link CatalogPriceAdjustment}), first as a preview.
 */
@RestController
public class CatalogPriceController {

  private final CatalogPriceAdjustment adjustment;

  /**
   * @param adjustment computes and stores the new prices
   */
  public CatalogPriceController(CatalogPriceAdjustment adjustment) {
    this.adjustment = adjustment;
  }

  /**
   * Body of {@code POST /api/catalog/price-adjustment}.
   *
   * @param articleIds the articles to change
   * @param serviceIds the services to change
   * @param percent the change, from −50 to +100 (e.g. 3 for +3 %)
   * @param rounding the step a new price is rounded to; null rounds to the cent
   * @param apply false for the preview, true to store the new prices
   */
  public record PriceAdjustmentRequest(
      List<Integer> articleIds,
      List<Integer> serviceIds,
      BigDecimal percent,
      CatalogPriceAdjustment.Rounding rounding,
      boolean apply) {}

  /**
   * Computes the new prices of the selected items and, with {@code apply}, stores them.
   *
   * @param request the selection and the change
   * @return each item with its current and new price; 400 without items or with a percentage out of
   *     range, 404 for an unknown item
   */
  @PostMapping("/api/catalog/price-adjustment")
  public CatalogPriceAdjustment.Result adjust(@RequestBody PriceAdjustmentRequest request) {
    return adjustment.adjust(
        request.articleIds(),
        request.serviceIds(),
        request.percent(),
        request.rounding(),
        request.apply());
  }
}
