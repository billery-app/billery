package de.billery.repository;

import de.billery.portability.CompanyFormat;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * Writes a company export into an empty company (#17, #76), whatever the columns: the import
 * inserts the columns the target table has (read from its metadata), so an export of an older or
 * newer schema of the same format version fits. Only tables of {@link CompanyFormat#TABLES} are
 * written (constants, never input); column names come from the target's own metadata, values are
 * bound as parameters. In SaaS row-level security and the column default put every row into the
 * active company.
 */
@Repository
public class CompanyImportRepository extends BaseRepository {

  /** Tables whose rows make a company "not empty" (templates and settings come with every one). */
  private static final List<String> BUSINESS_TABLES =
      List.of(
          "owner",
          "customer",
          "article",
          "service",
          "equipment",
          "invoice",
          "mail_account",
          "text_snippet",
          "service_package");

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public CompanyImportRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * @return whether the active company holds no business data yet
   */
  public boolean isEmpty() {
    return run(
        "check that the company is empty",
        () ->
            BUSINESS_TABLES.stream()
                .allMatch(
                    table ->
                        jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single()
                            == 0));
  }

  /**
   * Removes what every new company starts with and the import replaces: the default templates and
   * number series. Only called on an empty company, so no document refers to them.
   */
  public void removeStarterData() {
    run(
        "remove the starter templates and number series",
        () -> {
          jdbc.sql("DELETE FROM invoice_template").update();
          jdbc.sql("DELETE FROM document_number_series").update();
          return null;
        });
  }

  /**
   * @param table a table of the format
   * @return its columns (lower case) with their {@link java.sql.Types} in table order, without the
   *     tenant
   */
  public Map<String, Integer> columns(CompanyFormat.Table table) {
    requireTable(table);
    return run(
        "read the columns of " + table.name(),
        () ->
            jdbc.sql("SELECT * FROM " + table.name() + " WHERE 1 = 0")
                .query(
                    rs -> {
                      ResultSetMetaData meta = rs.getMetaData();
                      Map<String, Integer> columns = new LinkedHashMap<>();
                      for (int i = 1; i <= meta.getColumnCount(); i++) {
                        String name = meta.getColumnLabel(i).toLowerCase(Locale.ROOT);
                        if (!"tenant_id".equals(name)) {
                          columns.put(name, meta.getColumnType(i));
                        }
                      }
                      return columns;
                    }));
  }

  /**
   * Inserts one row and returns its new id.
   *
   * @param table a table of the format with an {@code id} column
   * @param values column to value, already in the target's types; no {@code id}
   * @return the generated id
   */
  public int insert(CompanyFormat.Table table, Map<String, Object> values) {
    requireTable(table);
    List<String> columns = new ArrayList<>(values.keySet());
    String sql =
        "INSERT INTO "
            + table.name()
            + " ("
            + String.join(", ", columns)
            + ") VALUES ("
            + String.join(", ", columns.stream().map(c -> ":" + c).toList())
            + ")";
    return run(
        "insert into " + table.name(),
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          JdbcClient.StatementSpec spec = jdbc.sql(sql);
          for (String column : columns) {
            spec = spec.param(column, values.get(column));
          }
          spec.update(keys, "id");
          return generatedId(keys);
        });
  }

  /**
   * Sets a reference the insert could not know yet (it pointed at a later row).
   *
   * @param table the table
   * @param id the row's new id
   * @param column the reference column (a column of the format's references)
   * @param value the referenced row's new id
   */
  public void setReference(CompanyFormat.Table table, int id, String column, int value) {
    requireTable(table);
    if (!CompanyFormat.REFERENCES.getOrDefault(table.name(), Map.of()).containsKey(column)) {
      throw new IllegalArgumentException("not a reference: " + table.name() + "." + column);
    }
    run(
        "set " + table.name() + "." + column,
        () ->
            jdbc.sql("UPDATE " + table.name() + " SET " + column + " = :value WHERE id = :id")
                .param("value", value)
                .param("id", id)
                .update());
  }

  private static void requireTable(CompanyFormat.Table table) {
    if (!CompanyFormat.TABLES.contains(table)) {
      throw new IllegalArgumentException("not a table of the company format: " + table.name());
    }
  }
}
