package de.billery.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the order of numbers that were given before it was recorded (#82): {@code number_year} and
 * {@code number_sequence} from numbers of the old structure {@code PREFIX-YEAR-COUNTER}. On
 * PostgreSQL {@code V6__number_order.sql} does this for the existing rows; this class does it for
 * an installed H2 database ({@code DatabaseMigration}) and for demo data loaded after the
 * migrations ({@code DatabaseInitializer}). Touches only rows without an order, so it can run on
 * every start.
 */
public final class NumberOrderBackfill {

  private static final Pattern OLD_STRUCTURE = Pattern.compile("^.+-(\\d{4})-(\\d{1,9})$");

  private NumberOrderBackfill() {}

  /**
   * Fills the order of every numbered document that has none and a number of the old structure.
   *
   * @param connection a connection to the database
   * @return how many documents got an order
   * @throws SQLException if the database cannot be read or written
   */
  public static int run(Connection connection) throws SQLException {
    int filled = 0;
    try (PreparedStatement select =
            connection.prepareStatement(
                "SELECT id, document_number FROM invoice"
                    + " WHERE number_year IS NULL AND document_number IS NOT NULL");
        PreparedStatement update =
            connection.prepareStatement(
                "UPDATE invoice SET number_year = ?, number_sequence = ? WHERE id = ?");
        ResultSet rows = select.executeQuery()) {
      while (rows.next()) {
        Matcher matcher = OLD_STRUCTURE.matcher(rows.getString("document_number"));
        if (matcher.matches()) {
          update.setInt(1, Integer.parseInt(matcher.group(1)));
          update.setInt(2, Integer.parseInt(matcher.group(2)));
          update.setInt(3, rows.getInt("id"));
          filled += update.executeUpdate();
        }
      }
    }
    return filled;
  }
}
