package de.billery.repository;

/**
 * The customer's display name in SQL (#119), the same rule as {@code Customer.getDisplayName()}:
 * the company name of a company, "first last" of a person. Shared by the queries that show or
 * search the customer of a document.
 */
public final class CustomerNames {

  private CustomerNames() {}

  /**
   * @param alias the alias of the {@code customer} table in the query (e.g. {@code c})
   * @return the expression, never {@code NULL}
   */
  public static String displayNameSql(String alias) {
    String a = alias + ".";
    return "CASE WHEN "
        + a
        + "customer_type = 'COMPANY' THEN COALESCE("
        + a
        + "company_name, '') ELSE TRIM(CONCAT(COALESCE("
        + a
        + "first_name, ''), ' ', COALESCE("
        + a
        + "last_name, ''))) END";
  }
}
