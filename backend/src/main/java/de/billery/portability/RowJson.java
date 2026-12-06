package de.billery.portability;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;

/**
 * One table row as the company export writes it: column name (lower case) to a JSON value. Numbers
 * of a decimal column are strings (no precision lost), dates {@code YYYY-MM-DD}, timestamps ISO
 * local date-time, flags booleans or numbers as the database stores them (H2 and PostgreSQL differ;
 * the import reads both). Excluded columns ({@link CompanyFormat#EXCLUDED_COLUMNS}) are left out.
 */
final class RowJson {

  private RowJson() {}

  /**
   * Reads the current row.
   *
   * @param row the result set on the row
   * @param uploads told about every upload address found in a text value
   * @return the row's values in column order
   * @throws SQLException if reading fails
   */
  static Map<String, Object> read(ResultSet row, Consumer<String> uploads) throws SQLException {
    ResultSetMetaData meta = row.getMetaData();
    Map<String, Object> values = new LinkedHashMap<>();
    for (int i = 1; i <= meta.getColumnCount(); i++) {
      String column = meta.getColumnLabel(i).toLowerCase(java.util.Locale.ROOT);
      if (CompanyFormat.EXCLUDED_COLUMNS.contains(column)) {
        continue;
      }
      Object value = value(row, i, meta.getColumnType(i));
      if (value instanceof String text) {
        findUploads(text, uploads);
      }
      values.put(column, value);
    }
    return values;
  }

  private static Object value(ResultSet row, int column, int type) throws SQLException {
    Object value =
        switch (type) {
          case Types.DECIMAL, Types.NUMERIC -> {
            BigDecimal decimal = row.getBigDecimal(column);
            yield decimal == null ? null : decimal.toPlainString();
          }
          case Types.DATE -> {
            LocalDate date = row.getObject(column, LocalDate.class);
            yield date == null ? null : date.toString();
          }
          case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> {
            LocalDateTime time = row.getObject(column, LocalDateTime.class);
            yield time == null ? null : time.toString();
          }
          case Types.CLOB,
              Types.NCLOB,
              Types.LONGVARCHAR,
              Types.LONGNVARCHAR,
              Types.VARCHAR,
              Types.NVARCHAR,
              Types.CHAR,
              Types.NCHAR ->
              row.getString(column);
          case Types.BOOLEAN, Types.BIT -> row.getBoolean(column);
          default -> row.getObject(column);
        };
    return row.wasNull() ? null : value;
  }

  private static void findUploads(String text, Consumer<String> uploads) {
    if (!text.contains("/uploads/")) {
      return;
    }
    Matcher matcher = CompanyFormat.UPLOAD_ADDRESS.matcher(text);
    while (matcher.find()) {
      uploads.accept(matcher.group());
    }
  }
}
