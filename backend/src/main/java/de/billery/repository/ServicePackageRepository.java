package de.billery.repository;

import de.billery.api.dto.ServicePackageDto;
import de.billery.api.dto.ServicePackageLineDto;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Service packages (#143) and their lines. A page loads its packages and then all their lines in
 * one query (with the current catalog values); an update replaces the lines in one transaction.
 */
@Repository
public class ServicePackageRepository extends BaseRepository {

  private static final String LINES =
      """
      SELECT l.id, l.package_id, l.parent_line_id, l.item_type, l.article_id, l.service_id,
             l.note, l.quantity, l.unit_price,
             a.article_name, a.article_description, a.unit AS article_unit,
             a.sales_value AS article_price, a.tax_rate_percent AS article_rate,
             s.servicename, s.service_description, s.unit AS service_unit,
             s.sales_value AS service_price, s.tax_rate_percent AS service_rate
      FROM service_package_line l
      LEFT JOIN article a ON a.id = l.article_id
      LEFT JOIN service s ON s.id = l.service_id
      WHERE l.package_id IN (:ids)
      ORDER BY l.package_id, l.sort_order, l.id
      """;

  private final JdbcClient jdbc;
  private final TransactionTemplate transactions;

  /**
   * @param jdbc the shared JdbcClient
   * @param transactions runs the writes of several rows as one
   */
  public ServicePackageRepository(JdbcClient jdbc, TransactionTemplate transactions) {
    super();
    this.jdbc = jdbc;
    this.transactions = transactions;
  }

  /**
   * One page in name order, each package with its lines.
   *
   * @param query matched against name and description (case-insensitive); empty for all
   * @param offset rows to skip
   * @param limit rows to return
   * @return the packages
   */
  public List<ServicePackageDto> page(String query, int offset, int limit) {
    String filter =
        query.isBlank()
            ? ""
            : " WHERE LOWER(name) LIKE :pattern ESCAPE '!'"
                + " OR LOWER(COALESCE(description, '')) LIKE :pattern ESCAPE '!'";
    List<ServicePackageDto> heads =
        run(
            "list service packages",
            () -> {
              JdbcClient.StatementSpec sql =
                  jdbc.sql(
                          "SELECT id, name, description FROM service_package"
                              + filter
                              + " ORDER BY LOWER(name), id LIMIT :limit OFFSET :offset")
                      .param("limit", limit)
                      .param("offset", offset);
              if (!query.isBlank()) {
                sql = sql.param("pattern", containsPattern(query.strip()));
              }
              return sql.query((rs, n) -> head(rs)).list();
            });
    return withLines(heads);
  }

  /**
   * @param id a package id
   * @return the package with its lines, or null if this company has none with that id
   */
  public ServicePackageDto find(int id) {
    List<ServicePackageDto> heads =
        run(
            "find service package",
            () ->
                jdbc.sql("SELECT id, name, description FROM service_package WHERE id = :id")
                    .param("id", id)
                    .query((rs, n) -> head(rs))
                    .list());
    return heads.isEmpty() ? null : withLines(heads).getFirst();
  }

  /**
   * @param articleIds articles the lines name
   * @param serviceIds services the lines name
   * @return whether all of them exist in this company
   */
  public boolean catalogHas(Set<Integer> articleIds, Set<Integer> serviceIds) {
    return count("article", articleIds) == articleIds.size()
        && count("service", serviceIds) == serviceIds.size();
  }

  /**
   * Adds a package with its lines.
   *
   * @param pkg a checked package
   * @return its new id
   */
  public int create(ServicePackageDto pkg) {
    return transactions.execute(
        status ->
            run(
                "create service package",
                () -> {
                  GeneratedKeyHolder keys = new GeneratedKeyHolder();
                  jdbc.sql("INSERT INTO service_package (name, description) VALUES (:name, :text)")
                      .param("name", pkg.name().strip())
                      .param("text", blankToNull(pkg.description()))
                      .update(keys, "id");
                  int id = generatedId(keys);
                  insertLines(id, null, pkg.lines());
                  return id;
                }));
  }

  /**
   * Replaces name, description and all lines.
   *
   * @param id the package
   * @param pkg a checked package
   * @return false if this company has no package with that id
   */
  public boolean update(int id, ServicePackageDto pkg) {
    return Boolean.TRUE.equals(
        transactions.execute(
            status ->
                run(
                    "update service package",
                    () -> {
                      int changed =
                          jdbc.sql(
                                  "UPDATE service_package SET name = :name, description = :text"
                                      + " WHERE id = :id")
                              .param("name", pkg.name().strip())
                              .param("text", blankToNull(pkg.description()))
                              .param("id", id)
                              .update();
                      if (changed != 1) {
                        return false;
                      }
                      jdbc.sql("DELETE FROM service_package_line WHERE package_id = :id")
                          .param("id", id)
                          .update();
                      insertLines(id, null, pkg.lines());
                      return true;
                    })));
  }

  /**
   * Deletes the package and its lines; documents it was inserted into keep their lines.
   *
   * @param id the package
   * @return false if this company has no package with that id
   */
  public boolean delete(int id) {
    return run(
        "delete service package",
        () -> jdbc.sql("DELETE FROM service_package WHERE id = :id").param("id", id).update() == 1);
  }

  private void insertLines(int packageId, Integer parentId, List<ServicePackageLineDto> lines) {
    int order = 0;
    for (ServicePackageLineDto line : lines) {
      String type = line.itemType().toUpperCase(Locale.ROOT);
      GeneratedKeyHolder keys = new GeneratedKeyHolder();
      jdbc.sql(
              """
              INSERT INTO service_package_line (package_id, parent_line_id, sort_order, item_type,
                  article_id, service_id, note, quantity, unit_price)
              VALUES (:pkg, :parent, :order, :type, :article, :service, :note, :quantity, :price)
              """)
          .param("pkg", packageId)
          .param("parent", parentId)
          .param("order", order)
          .param("type", type)
          .param("article", "ARTICLE".equals(type) ? line.itemId() : null)
          .param("service", "SERVICE".equals(type) ? line.itemId() : null)
          .param("note", "CUSTOM".equals(type) ? line.note() : null)
          .param("quantity", "CUSTOM".equals(type) ? BigDecimal.ZERO : line.quantity())
          .param("price", "CUSTOM".equals(type) ? null : line.unitPrice())
          .update(keys, "id");
      order++;
      if (!line.children().isEmpty()) {
        insertLines(packageId, generatedId(keys), line.children());
      }
    }
  }

  private int count(String table, Collection<Integer> ids) {
    if (ids.isEmpty()) {
      return 0;
    }
    String sql =
        "article".equals(table)
            ? "SELECT COUNT(*) FROM article WHERE id IN (:ids)"
            : "SELECT COUNT(*) FROM service WHERE id IN (:ids)";
    return run(
        "check catalog entries",
        () -> jdbc.sql(sql).param("ids", ids).query(Integer.class).single());
  }

  private List<ServicePackageDto> withLines(List<ServicePackageDto> heads) {
    if (heads.isEmpty()) {
      return heads;
    }
    List<Integer> ids = heads.stream().map(ServicePackageDto::id).toList();
    List<LineRow> rows =
        run(
            "list service package lines",
            () -> jdbc.sql(LINES).param("ids", ids).query((rs, n) -> line(rs)).list());
    Map<Integer, List<LineRow>> children = new LinkedHashMap<>();
    for (LineRow row : rows) {
      if (row.parentId() != null) {
        children.computeIfAbsent(row.parentId(), k -> new ArrayList<>()).add(row);
      }
    }
    Map<Integer, List<ServicePackageLineDto>> roots = new LinkedHashMap<>();
    for (LineRow row : rows) {
      if (row.parentId() == null) {
        List<ServicePackageLineDto> subs =
            children.getOrDefault(row.id(), List.of()).stream()
                .map(child -> child.line().withChildren(List.of()))
                .toList();
        roots
            .computeIfAbsent(row.packageId(), k -> new ArrayList<>())
            .add(row.line().withChildren(subs));
      }
    }
    return heads.stream()
        .map(
            h ->
                new ServicePackageDto(
                    h.id(), h.name(), h.description(), roots.getOrDefault(h.id(), List.of())))
        .toList();
  }

  private static ServicePackageDto head(ResultSet rs) throws SQLException {
    return new ServicePackageDto(
        rs.getInt("id"), rs.getString("name"), rs.getString("description"), List.of());
  }

  private static LineRow line(ResultSet rs) throws SQLException {
    String type = rs.getString("item_type").toLowerCase(Locale.ROOT);
    int parent = rs.getInt("parent_line_id");
    Integer parentId = rs.wasNull() ? null : parent;
    boolean article = "article".equals(type);
    boolean service = "service".equals(type);
    Integer itemId = null;
    if (article || service) {
      itemId = rs.getInt(article ? "article_id" : "service_id");
    }
    String prefix = article ? "article" : "service";
    ServicePackageLineDto line =
        new ServicePackageLineDto(
            type,
            itemId,
            rs.getString("note"),
            rs.getBigDecimal("quantity"),
            rs.getBigDecimal("unit_price"),
            article ? rs.getString("article_name") : service ? rs.getString("servicename") : null,
            article
                ? rs.getString("article_description")
                : service ? rs.getString("service_description") : null,
            article || service ? rs.getString(prefix + "_unit") : null,
            article || service ? rs.getBigDecimal(prefix + "_price") : null,
            article || service ? rs.getBigDecimal(prefix + "_rate") : null,
            List.of());
    return new LineRow(rs.getInt("id"), rs.getInt("package_id"), parentId, line);
  }

  private static String blankToNull(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }

  private record LineRow(int id, int packageId, Integer parentId, ServicePackageLineDto line) {}
}
