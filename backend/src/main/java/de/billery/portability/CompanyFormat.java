package de.billery.portability;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The company export format (#17, #76), version {@link #VERSION}: a ZIP with {@code manifest.json},
 * one JSON Lines file per table under {@code tables/} and the uploaded files under {@code files/}.
 * Documented in {@code docs/reference/company-export.md}; a change to what it contains is a new
 * version there and here.
 */
public final class CompanyFormat {

  /** The {@code format} of the manifest. */
  public static final String FORMAT = "billery-company";

  /** The version of the format; the import refuses versions it does not know. */
  public static final int VERSION = 1;

  /**
   * The tables of a company, parents before children (the order an import inserts them in), with
   * the column that orders their rows.
   */
  public static final List<Table> TABLES =
      List.of(
          new Table("owner", "id"),
          new Table("customer", "id"),
          new Table("article", "id"),
          new Table("service", "id"),
          new Table("equipment", "id"),
          new Table("text_snippet", "id"),
          new Table("service_package", "id"),
          new Table("service_package_line", "id"),
          new Table("unbilled_item", "id"),
          new Table("invoice_template", "id"),
          new Table("invoice", "id"),
          new Table("invoice_period", "id"),
          new Table("invoice_item", "id"),
          new Table("payment", "id"),
          new Table("document_history", "id"),
          new Table("document_number_series", "id"),
          new Table("user_settings", "setting_key"),
          new Table("mail_account", "id"),
          new Table("recurring_plan", "id"));

  /**
   * Columns that never leave the installation: the tenant (another installation has its own) and
   * the encrypted mail password (its key belongs to this installation; the account comes along, the
   * password is entered again).
   */
  public static final Set<String> EXCLUDED_COLUMNS = Set.of("tenant_id", "password_encrypted");

  /** Settings of the installation rather than the company (backups, updates, tour, language). */
  private static final Pattern INSTALLATION_SETTING =
      Pattern.compile("numbering_lock|backup_.*|update_check|tour_.*|ui_language|migration_.*");

  /**
   * An upload address in any form the storages write ({@code /uploads/<name>}, absolute with this
   * server's address, SaaS {@code /uploads/<tenant>/<name>?sig=…}); group 1 is the file name.
   */
  public static final Pattern UPLOAD_ADDRESS =
      Pattern.compile(
          "(?:https?://[^\\s\"'<>()]+?)?/uploads/(?:\\d+/)?([A-Za-z0-9][A-Za-z0-9._-]{0,200})"
              + "(?:\\?sig=[A-Za-z0-9_=-]+)?");

  /**
   * The references between the tables of a company: table to column to the table its ids point
   * into. The import gives every row a new id and rewrites these columns. {@code
   * invoice_item.item_id} points into {@code article} or {@code service} by the row's {@code
   * item_type} ({@link #itemTarget}).
   */
  public static final Map<String, Map<String, String>> REFERENCES =
      Map.of(
          "service", Map.of("article_id", "article", "equipment_id", "equipment"),
          "service_package_line",
              Map.of(
                  "package_id", "service_package",
                  "parent_line_id", "service_package_line",
                  "article_id", "article",
                  "service_id", "service"),
          "invoice",
              Map.of(
                  "customer_id", "customer",
                  "version_group_id", "invoice",
                  "parent_invoice_id", "invoice",
                  "period_id", "invoice_period",
                  "converted_to_invoice_id", "invoice",
                  "template_id", "invoice_template",
                  "cancels_invoice_id", "invoice",
                  "dunned_invoice_id", "invoice"),
          "invoice_period",
              Map.of("parent_invoice_id", "invoice", "previous_period_id", "invoice_period"),
          "invoice_item",
              Map.of(
                  "invoice_id", "invoice",
                  "parent_item_id", "invoice_item",
                  "item_id", "",
                  "unbilled_item_id", "unbilled_item"),
          "unbilled_item", Map.of("customer_id", "customer", "item_id", ""),
          "payment", Map.of("invoice_id", "invoice", "reverses_payment_id", "payment"),
          "document_history", Map.of("invoice_id", "invoice"),
          "recurring_plan", Map.of("source_invoice_id", "invoice"));

  /**
   * Columns the import empties: who acted in the source (a user of another installation; in SaaS
   * the column would otherwise default to the importing user, a false attribution).
   */
  public static final Set<String> FOREIGN_USER_COLUMNS = Set.of("performed_by");

  private CompanyFormat() {}

  /**
   * @param itemType {@code invoice_item.item_type}
   * @return the table {@code item_id} points into, null for a free line (custom note)
   */
  public static String itemTarget(Object itemType) {
    String type = String.valueOf(itemType).toUpperCase(java.util.Locale.ROOT);
    return switch (type) {
      case "ARTICLE" -> "article";
      case "SERVICE" -> "service";
      default -> null;
    };
  }

  /**
   * @param key a {@code user_settings} key
   * @return whether it belongs to the company (and is exported)
   */
  public static boolean isCompanySetting(String key) {
    return !INSTALLATION_SETTING.matcher(key).matches();
  }

  /**
   * A table of the format.
   *
   * @param name the table, also the name of its file {@code tables/<name>.jsonl}
   * @param orderBy the column its rows are written in the order of
   */
  public record Table(String name, String orderBy) {}
}
