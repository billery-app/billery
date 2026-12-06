package de.billery.repository;

import de.billery.portability.CompanyFormat;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads a company's tables row by row for the company export (#17, #76), whatever their columns:
 * the export writes every column but the excluded ones, so a new column is exported without a
 * change here. Only the tables of {@link CompanyFormat#TABLES} are read (their names are constants,
 * never input). In SaaS row-level security limits every query to the active company.
 */
@Repository
public class CompanyDataRepository extends BaseRepository {

  /** Rows the driver fetches at a time: one table never sits in memory as a whole. */
  static final int FETCH_SIZE = 500;

  private final JdbcClient jdbc;

  /**
   * @param jdbc the shared JdbcClient
   */
  public CompanyDataRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /** Handles one row; the result set stands on it. */
  @FunctionalInterface
  public interface RowHandler {
    /**
     * @param row the result set on the current row
     * @throws SQLException if reading fails
     */
    void handle(ResultSet row) throws SQLException;
  }

  /**
   * Streams the rows of one table of the format, in the order of its key.
   *
   * @param table a table of {@link CompanyFormat#TABLES}
   * @param handler called once per row
   */
  public void eachRow(CompanyFormat.Table table, RowHandler handler) {
    if (!CompanyFormat.TABLES.contains(table)) {
      throw new IllegalArgumentException("not a table of the company export: " + table.name());
    }
    run(
        "read " + table.name() + " for the company export",
        () -> {
          // A positive fetch size makes PostgreSQL stream the rows through a cursor (the export
          // runs in a transaction); without it the driver would load the whole table first.
          jdbc.sql("SELECT * FROM " + table.name() + " ORDER BY " + table.orderBy())
              .withFetchSize(FETCH_SIZE)
              .query((RowCallbackHandler) handler::handle);
          return null;
        });
  }
}
