package de.billery.repository;

import de.billery.data.Customer;
import de.billery.data.CustomerPrice;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Persistence of {@code customer_price} rows (#142), catalog existence checks and template lookups
 * for {@link CustomerRepository}, kept separate so {@link CustomerRepository} stays small (#84).
 */
final class CustomerPriceQueries {

  private static final RowMapper<CustomerPrice> PRICE_MAPPER =
      (rs, rowNum) -> {
        String dbType = rs.getString("item_type");
        boolean article = "ARTICLE".equalsIgnoreCase(dbType);
        return new CustomerPrice(
            article ? "article" : "service",
            article ? rs.getInt("article_id") : rs.getInt("service_id"),
            rs.getBigDecimal("unit_price"));
      };

  private final JdbcClient jdbc;

  CustomerPriceQueries(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  List<CustomerPrice> findForCustomer(int customerId) {
    return jdbc.sql(
            "SELECT item_type, article_id, service_id, unit_price"
                + " FROM customer_price WHERE customer_id = :id ORDER BY id")
        .param("id", customerId)
        .query(PRICE_MAPPER)
        .list();
  }

  /** Attaches customer prices to every customer in one batch query. */
  void attachAll(Collection<Customer> customers) {
    if (customers.isEmpty()) {
      return;
    }
    List<Integer> ids = customers.stream().map(Customer::getId).toList();
    Map<Integer, List<CustomerPrice>> byCustomer = new HashMap<>();
    jdbc.sql(
            "SELECT customer_id, item_type, article_id, service_id, unit_price"
                + " FROM customer_price WHERE customer_id IN (:ids) ORDER BY id")
        .param("ids", ids)
        .query(
            rs -> {
              while (rs.next()) {
                int cid = rs.getInt("customer_id");
                String dbType = rs.getString("item_type");
                boolean article = "ARTICLE".equalsIgnoreCase(dbType);
                byCustomer
                    .computeIfAbsent(cid, k -> new ArrayList<>())
                    .add(
                        new CustomerPrice(
                            article ? "article" : "service",
                            article ? rs.getInt("article_id") : rs.getInt("service_id"),
                            rs.getBigDecimal("unit_price")));
              }
            });
    for (Customer customer : customers) {
      customer.setItemPrices(byCustomer.getOrDefault(customer.getId(), List.of()));
    }
  }

  void replace(int customerId, List<CustomerPrice> prices) {
    jdbc.sql("DELETE FROM customer_price WHERE customer_id = :id").param("id", customerId).update();
    if (prices == null || prices.isEmpty()) {
      return;
    }
    for (CustomerPrice price : prices) {
      boolean article = "article".equals(price.itemType().toLowerCase(Locale.ROOT));
      jdbc.sql(
              "INSERT INTO customer_price (customer_id, item_type, article_id, service_id,"
                  + " unit_price) VALUES (:customerId, :itemType, :articleId, :serviceId,"
                  + " :unitPrice)")
          .param("customerId", customerId)
          .param("itemType", article ? "ARTICLE" : "SERVICE")
          .param("articleId", article ? price.itemId() : null)
          .param("serviceId", article ? null : price.itemId())
          .param("unitPrice", price.unitPrice())
          .update();
    }
  }

  boolean templateExists(int templateId) {
    return jdbc.sql("SELECT COUNT(*) FROM invoice_template WHERE id = :id")
            .param("id", templateId)
            .query(Integer.class)
            .single()
        > 0;
  }

  /** Whether every article and service referenced by the given customer prices exists. */
  boolean allCatalogItemsExist(List<CustomerPrice> prices) {
    List<Integer> articleIds =
        prices.stream()
            .filter(p -> "article".equals(p.itemType()))
            .map(CustomerPrice::itemId)
            .distinct()
            .toList();
    if (!articleIds.isEmpty()) {
      int found =
          jdbc.sql("SELECT COUNT(*) FROM article WHERE id IN (:ids)")
              .param("ids", articleIds)
              .query(Integer.class)
              .single();
      if (found != articleIds.size()) {
        return false;
      }
    }
    List<Integer> serviceIds =
        prices.stream()
            .filter(p -> "service".equals(p.itemType()))
            .map(CustomerPrice::itemId)
            .distinct()
            .toList();
    if (!serviceIds.isEmpty()) {
      int found =
          jdbc.sql("SELECT COUNT(*) FROM service WHERE id IN (:ids)")
              .param("ids", serviceIds)
              .query(Integer.class)
              .single();
      return found == serviceIds.size();
    }
    return true;
  }
}
