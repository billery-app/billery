package de.billery.portability;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Turns a value of the export (JSON: string, number, boolean, null) into the type of the target
 * column: decimals from their exact text, dates and timestamps from ISO, flags between boolean (H2)
 * and number (PostgreSQL), so an export of one database imports into the other.
 */
final class ImportValues {

  private ImportValues() {}

  /**
   * @param value the exported value
   * @param sqlType the target column's {@link Types}
   * @return the value to bind
   */
  static Object coerce(Object value, int sqlType) {
    if (value == null) {
      return null;
    }
    return switch (sqlType) {
      case Types.DECIMAL, Types.NUMERIC -> new BigDecimal(String.valueOf(value));
      case Types.DATE -> LocalDate.parse(String.valueOf(value));
      case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE ->
          LocalDateTime.parse(String.valueOf(value));
      case Types.BOOLEAN, Types.BIT -> truth(value);
      case Types.SMALLINT, Types.TINYINT, Types.INTEGER ->
          value instanceof Boolean flag ? (flag ? 1 : 0) : ((Number) number(value)).intValue();
      case Types.BIGINT -> ((Number) number(value)).longValue();
      case Types.DOUBLE, Types.FLOAT, Types.REAL -> ((Number) number(value)).doubleValue();
      default -> value instanceof String ? value : String.valueOf(value);
    };
  }

  private static boolean truth(Object value) {
    if (value instanceof Boolean flag) {
      return flag;
    }
    if (value instanceof Number number) {
      return number.intValue() != 0;
    }
    return Boolean.parseBoolean(String.valueOf(value)) || "1".equals(String.valueOf(value));
  }

  private static Object number(Object value) {
    return value instanceof Number ? value : new BigDecimal(String.valueOf(value));
  }
}
