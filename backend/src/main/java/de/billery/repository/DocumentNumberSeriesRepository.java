package de.billery.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Per-type, per-year counters for document numbers ({@code document_number_series}).
 *
 * <p>{@link #getNextNumber} increments with a single {@code UPDATE} first, which takes the row lock
 * and so serialises concurrent callers at the database level. It runs in a transaction of its own
 * or, when called inside one (a document save), joins it, so the increment is rolled back together
 * with a failed save and a failed save leaves no gap in the number sequence.
 */
@Repository
public class DocumentNumberSeriesRepository extends BaseRepository {

  private static final String INCREMENT_SQL =
      "UPDATE document_number_series SET last_number = last_number + 1"
          + " WHERE document_type_id = :type AND doc_year = :year";
  private static final String INSERT_SQL =
      "INSERT INTO document_number_series (document_type_id, doc_year, last_number)"
          + " VALUES (:type, :year, 1)";
  private static final String SELECT_SQL =
      "SELECT last_number FROM document_number_series"
          + " WHERE document_type_id = :type AND doc_year = :year";

  private final JdbcClient jdbc;

  /** Runs each write in one database transaction. */
  private final TransactionTemplate transactions;

  /**
   * Creates the repository.
   *
   * @param jdbc the shared JdbcClient
   * @param transactions runs each write in one database transaction
   */
  public DocumentNumberSeriesRepository(JdbcClient jdbc, TransactionTemplate transactions) {
    super();
    this.transactions = transactions;
    this.jdbc = jdbc;
  }

  /**
   * Reserves and returns the next number for the given document type and year (1 for the first
   * document of a year).
   *
   * @param documentTypeId the document type
   * @param year the calendar year
   * @return the reserved number
   * @throws de.billery.data.DatabaseException if the counter cannot be updated
   */
  public int getNextNumber(int documentTypeId, int year) {
    return transactions.execute(
        status ->
            run(
                "getNextNumber",
                () -> {
                  if (execute(INCREMENT_SQL, documentTypeId, year) == 0) {
                    execute(INSERT_SQL, documentTypeId, year);
                  }
                  return readLastNumber(documentTypeId, year);
                }));
  }

  /**
   * Returns the last number handed out for the given type and year, without reserving one.
   *
   * @param documentTypeId the document type
   * @param year the calendar year
   * @return the last number, or 0 if none has been issued yet
   */
  public int getLastNumber(int documentTypeId, int year) {
    return run("getLastNumber", () -> readLastNumber(documentTypeId, year));
  }

  /**
   * Whether a document of another type already carries a number with this prefix ({@code
   * <prefix>-…}, case ignored: {@code an-2026-001} and {@code AN-2026-001} read as the same
   * number), so that giving the prefix to {@code documentTypeId} could hand out a number twice.
   *
   * @param prefix the prefix to check
   * @param documentTypeId the type that would get it
   * @return {@code true} if another type's document starts with {@code <prefix>-}
   */
  public boolean isPrefixUsedByOtherType(String prefix, int documentTypeId) {
    String lower = prefix.toLowerCase(java.util.Locale.ROOT);
    String pattern = lower.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "-%";
    return run(
        "isPrefixUsedByOtherType",
        () ->
            jdbc.sql(
                        "SELECT COUNT(*) FROM invoice WHERE LOWER(document_number) LIKE :pattern ESCAPE '!'"
                            + " AND document_type_id <> :type")
                    .param("pattern", pattern)
                    .param("type", documentTypeId)
                    .query(Integer.class)
                    .single()
                > 0);
  }

  /**
   * Sets the last number of a series, so the next one continues from there ("Nächste Nummer", #82).
   * Only ever raises it: a lower value is ignored, so no number can come twice.
   *
   * @param documentTypeId the document type
   * @param year the year of the series, 0 for a counter that never starts again
   * @param lastNumber the new last number
   */
  public void raiseLastNumber(int documentTypeId, int year, int lastNumber) {
    run(
        "raiseLastNumber",
        () -> {
          int current = readLastNumber(documentTypeId, year);
          if (lastNumber <= current) {
            return null;
          }
          if (jdbc.sql(
                      "UPDATE document_number_series SET last_number = :last"
                          + " WHERE document_type_id = :type AND doc_year = :year")
                  .param("last", lastNumber)
                  .param("type", documentTypeId)
                  .param("year", year)
                  .update()
              == 0) {
            jdbc.sql(
                    "INSERT INTO document_number_series (document_type_id, doc_year, last_number)"
                        + " VALUES (:type, :year, :last)")
                .param("type", documentTypeId)
                .param("year", year)
                .param("last", lastNumber)
                .update();
          }
          return null;
        });
  }

  /**
   * @param number a document number
   * @return whether a document already carries it (case ignored, as people read numbers)
   */
  public boolean isNumberTaken(String number) {
    return run(
        "isNumberTaken",
        () ->
            jdbc.sql("SELECT COUNT(*) FROM invoice WHERE LOWER(document_number) = :number")
                    .param("number", number.toLowerCase(java.util.Locale.ROOT))
                    .query(Integer.class)
                    .single()
                > 0);
  }

  /**
   * @return every number documents carry, without version suffixes, with its document type
   */
  public java.util.List<java.util.Map.Entry<Integer, String>> takenNumbers() {
    return run(
        "takenNumbers",
        () ->
            jdbc.sql(
                    "SELECT document_type_id, document_number FROM invoice"
                        + " WHERE document_number IS NOT NULL AND document_number <> ''")
                .query(
                    (rs, row) -> {
                      String number = rs.getString("document_number");
                      int slash = number.indexOf('/');
                      return java.util.Map.entry(
                          rs.getInt("document_type_id"),
                          slash < 0 ? number : number.substring(0, slash));
                    })
                .list());
  }

  /**
   * Records where a document's number stands in the order numbers were given: the year of its date
   * and its counter. The document list sorts by them (#82), because the number's text sorts wrong
   * for structures like {@code R9} / {@code R10}.
   *
   * @param documentNumber the number just given (unique)
   * @param year the year of the document's date
   * @param sequence its counter
   */
  public void recordOrder(String documentNumber, int year, int sequence) {
    run(
        "recordOrder",
        () ->
            jdbc.sql(
                    "UPDATE invoice SET number_year = :year, number_sequence = :sequence"
                        + " WHERE document_number = :number")
                .param("year", year)
                .param("sequence", sequence)
                .param("number", documentNumber)
                .update());
  }

  private int execute(String sql, int documentTypeId, int year) {
    return jdbc.sql(sql).param("type", documentTypeId).param("year", year).update();
  }

  private int readLastNumber(int documentTypeId, int year) {
    return jdbc.sql(SELECT_SQL)
        .param("type", documentTypeId)
        .param("year", year)
        .query(Integer.class)
        .optional()
        .orElse(0);
  }
}
