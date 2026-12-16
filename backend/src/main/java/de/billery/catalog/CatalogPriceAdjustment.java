package de.billery.catalog;

import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.Article;
import de.billery.data.Service;
import de.billery.repository.ArticleRepository;
import de.billery.repository.ServiceRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Raises or lowers the sales prices of selected catalog items by a percentage, e.g. +3 % at the
 * turn of the year: an article's sales price, a service's price. The purchase price stays. The same
 * calculation serves the preview ({@code apply = false}) and the change, so the preview shows
 * exactly what is stored. Documents keep their prices: a line holds its own unit price.
 */
@org.springframework.stereotype.Service
public class CatalogPriceAdjustment {

  /** The steps a new price is rounded to, half up. */
  public enum Rounding {
    /** To the cent: 75.00 + 3 % = 77.25. */
    CENT("0.01"),
    /** To ten cents. */
    TEN_CENTS("0.10"),
    /** To 50 cents: 77.25 → 77.50. */
    HALF_EURO("0.50"),
    /** To whole euros: 77.25 → 77.00. */
    EURO("1.00");

    private final BigDecimal step;

    Rounding(String step) {
      this.step = new BigDecimal(step);
    }

    BigDecimal round(BigDecimal price) {
      return price.divide(step, 0, RoundingMode.HALF_UP).multiply(step).setScale(2);
    }
  }

  /** The smallest change: halving all prices is the most a slip may do. */
  static final BigDecimal MIN_PERCENT = new BigDecimal("-50");

  /** The largest change. */
  static final BigDecimal MAX_PERCENT = new BigDecimal("100");

  /**
   * One price and what it becomes.
   *
   * @param id the article or service
   * @param name its name
   * @param before the current price
   * @param after the new price
   */
  public record Change(int id, String name, BigDecimal before, BigDecimal after) {}

  /**
   * The result.
   *
   * @param articles the articles' sales prices
   * @param services the services' prices
   * @param applied whether they were stored
   */
  public record Result(List<Change> articles, List<Change> services, boolean applied) {}

  private final ArticleRepository articles;
  private final ServiceRepository services;
  private final TransactionTemplate transactions;

  /**
   * @param articles reads and updates the articles
   * @param services reads and updates the services
   * @param transactions stores every new price or none
   */
  public CatalogPriceAdjustment(
      ArticleRepository articles, ServiceRepository services, TransactionTemplate transactions) {
    this.articles = articles;
    this.services = services;
    this.transactions = transactions;
  }

  /**
   * Computes the new prices and, with {@code apply}, stores them in one transaction.
   *
   * @param articleIds the articles; null or empty for none
   * @param serviceIds the services; null or empty for none
   * @param percent the change, from −50 to +100
   * @param rounding the step a new price is rounded to; null rounds to the cent
   * @param apply false for the preview
   * @return every selected item with its current and new price
   * @throws ApiException 400 without items or with a percentage out of range, 404 for an unknown
   *     item
   */
  public Result adjust(
      List<Integer> articleIds,
      List<Integer> serviceIds,
      BigDecimal percent,
      Rounding rounding,
      boolean apply) {
    Set<Integer> articleSet = articleIds == null ? Set.of() : new LinkedHashSet<>(articleIds);
    Set<Integer> serviceSet = serviceIds == null ? Set.of() : new LinkedHashSet<>(serviceIds);
    if (percent == null
        || percent.compareTo(MIN_PERCENT) < 0
        || percent.compareTo(MAX_PERCENT) > 0
        || articleSet.isEmpty() && serviceSet.isEmpty()) {
      throw ApiException.badRequest(RequestErrorCode.PRICE_ADJUSTMENT_INVALID);
    }
    Rounding step = rounding == null ? Rounding.CENT : rounding;
    BigDecimal factor = BigDecimal.ONE.add(percent.movePointLeft(2));
    Result result =
        transactions.execute(
            status -> {
              List<Article> foundArticles = articles.findByIds(articleSet);
              List<Service> foundServices = services.findByIds(serviceSet);
              if (foundArticles.size() != articleSet.size()
                  || foundServices.size() != serviceSet.size()) {
                throw ApiException.notFound(RequestErrorCode.NOT_FOUND);
              }
              List<Change> articleChanges = new ArrayList<>();
              for (Article article : foundArticles) {
                BigDecimal after = step.round(article.getSalesValue().multiply(factor));
                articleChanges.add(
                    new Change(article.getId(), article.getName(), article.getSalesValue(), after));
                if (apply) {
                  article.setSalesValue(after);
                  articles.update(article);
                }
              }
              List<Change> serviceChanges = new ArrayList<>();
              for (Service service : foundServices) {
                BigDecimal after = step.round(service.getPrice().multiply(factor));
                serviceChanges.add(
                    new Change(service.getId(), service.getName(), service.getPrice(), after));
                if (apply) {
                  service.setPrice(after);
                  services.update(service);
                }
              }
              return new Result(List.copyOf(articleChanges), List.copyOf(serviceChanges), apply);
            });
    return result;
  }
}
