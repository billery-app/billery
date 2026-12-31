package de.billery.db;

import de.billery.data.InvoiceItem;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Schema changes of the H2 database of the desktop app after v0.3.0, its first release.
 *
 * <p>A new desktop installation gets {@code scheme-h2.sql}, which always has the current schema; an
 * installed one (v0.3.0 or later) gets the steps here on every start. No installation existed
 * before v0.3.0, so the 22 steps that repaired older development databases were removed: on a
 * database that v0.3.0 created they changed nothing (checked by building the schema with and
 * without them and comparing columns, constraints, indexes and rows).
 *
 * <p>A schema change after v0.3.0 adds a step here (an idempotent method that checks before it
 * changes, e.g. {@code ALTER TABLE ... ADD COLUMN IF NOT EXISTS}; identifiers in the metadata are
 * upper case on H2), the same change to both {@code scheme-h2.sql} files, and a Flyway migration
 * for PostgreSQL. PostgreSQL never runs these steps.
 */
public final class DatabaseMigration {

  /**
   * Blocks of the default dunning template "Standardmahnung" (#70). The same JSON is in {@code
   * V7__dunning.sql} and both {@code scheme-h2.sql} files ({@code DunningTemplateSeedTest}).
   */
  public static final String DUNNING_TEMPLATE_BLOCKS =
      "[{\"id\":\"seed-hdr\",\"type\":\"header\",\"order\":0,\"data\":{\"companyName\":\"{{firma}}\",\"companySlogan\":\"\",\"logoUrl\":\"\"},\"config\":{\"layout\":\"logo-left\",\"showSlogan\":true}},{\"id\":\"seed-addr-s\",\"type\":\"address\",\"order\":1,\"data\":{\"role\":\"sender\",\"name\":\"{{firma}}\",\"address\":\"{{adresse}}\",\"email\":\"{{email}}\",\"phone\":\"{{telefon}}\",\"vatId\":\"{{ust_id}}\"},\"config\":{\"showLabels\":true,\"label\":\"Absender\"}},{\"id\":\"seed-addr-r\",\"type\":\"address\",\"order\":2,\"data\":{\"role\":\"receiver\",\"name\":\"{{kunde}}\",\"address\":\"{{kunde_strasse}}, {{kunde_plz_ort}}\",\"email\":\"{{kunde_email}}\",\"phone\":\"{{kunde_telefon}}\",\"vatId\":\"\"},\"config\":{\"showLabels\":true,\"label\":\"Empfänger\"}},{\"id\":\"seed-meta\",\"type\":\"invoice-meta\",\"order\":3,\"data\":{\"invoiceTitle\":\"{{mahnstufe}}\",\"invoiceId\":\"{{rechnungsnummer}}\",\"invoiceDate\":\"{{rechnungsdatum}}\",\"dueDate\":\"{{faelligkeitsdatum}}\",\"orderNumber\":\"\"},\"config\":{\"showOrderNumber\":false,\"alignment\":\"right\"}},{\"id\":\"seed-letter\",\"type\":\"notes\",\"order\":4,\"data\":{\"content\":\"{{notizen}}\"},\"config\":{\"showTitle\":false,\"showBox\":false}},{\"id\":\"seed-amount\",\"type\":\"notes\",\"order\":5,\"data\":{\"content\":\"Offener Rechnungsbetrag: {{offener_betrag}}\\nBisherige Mahngebühren: {{bisherige_mahngebuehren}}\\nMahngebühr: {{mahngebuehr}}\\nZu zahlen: {{mahnbetrag}}\"},\"config\":{\"showTitle\":true,\"title\":\"Zahlbetrag\",\"showBox\":true}},{\"id\":\"seed-pay\",\"type\":\"payment\",\"order\":6,\"data\":{\"paymentMethod\":\"Banküberweisung\",\"bankName\":\"{{bank_name}}\",\"iban\":\"{{iban}}\",\"bic\":\"{{bic}}\",\"reference\":\"{{verwendungszweck}}\"},\"config\":{\"showBic\":true}},{\"id\":\"seed-foot\",\"type\":\"footer\",\"order\":7,\"data\":{\"text\":\"\",\"website\":\"{{website}}\",\"registrationNumber\":\"\",\"taxNumber\":\"{{ust_id}}\"},\"config\":{\"layout\":\"centered\"}}]";

  private DatabaseMigration() {}

  /**
   * Brings an installed H2 database to the current schema. Runs on every start (after {@code
   * scheme-h2.sql} on a new database), so every step must be a no-op when already applied.
   *
   * @throws DatabaseException if a step fails; the application must not start on a half-migrated
   *     schema
   */
  public static void runMigrations() {
    addOwnerLogo();
    addRecurringPlans();
    addNumberOrder();
    addDunning();
    addCustomerCompany();
    addRecurringServicePeriod();
    widenQuantity();
    copyOfferValidity();
    addUnbilledItems();
    addTextSnippets();
    addServicePackages();
    DocumentLayoutMigration.splitSharedLayouts();
    addCustomerPresets();
    execute(
        "add invoice.billing_snapshot",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS billing_snapshot TEXT");
  }

  /** Customer presets (#142, PostgreSQL V17): defaults, presets, and customer catalog prices. */
  static void addCustomerPresets() {
    execute(
        "add owner.payment_term_days",
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS payment_term_days INT");
    execute(
        "add owner.cash_discount_percent",
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)");
    execute(
        "add owner.cash_discount_days",
        "ALTER TABLE owner ADD COLUMN IF NOT EXISTS cash_discount_days INT");
    execute(
        "add customer.payment_term_days",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS payment_term_days INT");
    execute(
        "add customer.cash_discount_percent",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)");
    execute(
        "add customer.cash_discount_days",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS cash_discount_days INT");
    execute(
        "add customer.discount_percent",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS discount_percent DECIMAL(5,2)");
    execute(
        "add customer.billing_street",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_street VARCHAR(255)");
    execute(
        "add customer.billing_house_number",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_house_number INT");
    execute(
        "add customer.billing_postal_code",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_postal_code VARCHAR(20)");
    execute(
        "add customer.billing_city",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS billing_city VARCHAR(255)");
    execute(
        "add customer.preferred_template_id",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS preferred_template_id INT");
    execute(
        "add invoice.cash_discount_percent",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS cash_discount_percent DECIMAL(5,2)");
    execute(
        "add invoice.cash_discount_days",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS cash_discount_days INT");
    execute(
        "create customer_price",
        """
        CREATE TABLE IF NOT EXISTS customer_price (
            id INT AUTO_INCREMENT PRIMARY KEY,
            customer_id INT NOT NULL,
            item_type VARCHAR(20) NOT NULL CHECK (item_type IN ('ARTICLE', 'SERVICE')),
            article_id INT,
            service_id INT,
            unit_price DECIMAL(10,2) NOT NULL CHECK (unit_price >= 0),
            FOREIGN KEY (customer_id) REFERENCES customer(id) ON DELETE CASCADE,
            FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE,
            FOREIGN KEY (service_id) REFERENCES service(id) ON DELETE CASCADE,
            CHECK ((item_type = 'ARTICLE' AND article_id IS NOT NULL AND service_id IS NULL)
                OR (item_type = 'SERVICE' AND service_id IS NOT NULL AND article_id IS NULL)),
            CONSTRAINT uq_customer_price_article UNIQUE (customer_id, article_id),
            CONSTRAINT uq_customer_price_service UNIQUE (customer_id, service_id)
        )""");
  }

  /** Service packages (#143, PostgreSQL V15); a line follows its package and catalog entry. */
  static void addServicePackages() {
    execute(
        "create service_package",
        """
        CREATE TABLE IF NOT EXISTS service_package (
            id INT AUTO_INCREMENT PRIMARY KEY,
            name VARCHAR(120) NOT NULL,
            description TEXT
        )""");
    execute(
        "create service_package_line",
        """
        CREATE TABLE IF NOT EXISTS service_package_line (
            id INT AUTO_INCREMENT PRIMARY KEY,
            package_id INT NOT NULL,
            parent_line_id INT,
            sort_order INT NOT NULL DEFAULT 0,
            item_type VARCHAR(20) NOT NULL CHECK (item_type IN ('ARTICLE', 'SERVICE', 'CUSTOM')),
            article_id INT,
            service_id INT,
            note TEXT,
            quantity DECIMAL(12,4) NOT NULL DEFAULT 1 CHECK (quantity >= 0),
            unit_price DECIMAL(10,2) CHECK (unit_price >= 0),
            FOREIGN KEY (package_id) REFERENCES service_package(id) ON DELETE CASCADE,
            FOREIGN KEY (parent_line_id) REFERENCES service_package_line(id) ON DELETE CASCADE,
            FOREIGN KEY (article_id) REFERENCES article(id) ON DELETE CASCADE,
            FOREIGN KEY (service_id) REFERENCES service(id) ON DELETE CASCADE,
            CHECK ((item_type = 'ARTICLE' AND article_id IS NOT NULL AND service_id IS NULL)
                OR (item_type = 'SERVICE' AND service_id IS NOT NULL AND article_id IS NULL)
                OR (item_type = 'CUSTOM' AND article_id IS NULL AND service_id IS NULL
                    AND parent_line_id IS NOT NULL))
        )""");
  }

  /** Company text snippets (#144, PostgreSQL V14). */
  static void addTextSnippets() {
    execute(
        "create text_snippet",
        """
        CREATE TABLE IF NOT EXISTS text_snippet (
            id INT AUTO_INCREMENT PRIMARY KEY,
            name VARCHAR(120) NOT NULL,
            body TEXT NOT NULL,
            document_notes SMALLINT NOT NULL DEFAULT 0 CHECK (document_notes IN (0, 1)),
            line_description SMALLINT NOT NULL DEFAULT 0 CHECK (line_description IN (0, 1)),
            free_text SMALLINT NOT NULL DEFAULT 0 CHECK (free_text IN (0, 1)),
            mail SMALLINT NOT NULL DEFAULT 0 CHECK (mail IN (0, 1)),
            CHECK (document_notes + line_description + free_text + mail > 0)
        )""");
  }

  /** The company logo with the company data (#94; PostgreSQL: {@code V4__owner_logo.sql}). */
  static void addOwnerLogo() {
    execute(
        "add owner.logo_url", "ALTER TABLE owner ADD COLUMN IF NOT EXISTS logo_url VARCHAR(2048)");
  }

  /** Recurring invoices (#71; PostgreSQL: {@code V5__recurring_plans.sql}). */
  static void addRecurringPlans() {
    execute(
        "create recurring_plan",
        """
        CREATE TABLE IF NOT EXISTS recurring_plan (
            id INT AUTO_INCREMENT PRIMARY KEY,
            source_invoice_id INT NOT NULL,
            interval_months SMALLINT NOT NULL,
            start_date DATE NOT NULL,
            end_date DATE,
            next_date DATE NOT NULL,
            active SMALLINT NOT NULL DEFAULT 1,
            unseen_drafts INT NOT NULL DEFAULT 0,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            FOREIGN KEY (source_invoice_id) REFERENCES invoice(id) ON DELETE CASCADE
        )""");
  }

  /** The order of document numbers (#82; PostgreSQL: {@code V6__number_order.sql}). */
  static void addNumberOrder() {
    execute(
        "add invoice.number_year", "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS number_year INT");
    execute(
        "add invoice.number_sequence",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS number_sequence INT");
    try (Connection connection = Database.getConnection()) {
      NumberOrderBackfill.run(connection);
    } catch (SQLException e) {
      throw new DatabaseException("H2 migration failed: number order", e);
    }
  }

  /**
   * Payment reminders and dunning letters (#70; PostgreSQL: {@code V7__dunning.sql}): document type
   * 7, the dunning columns of {@code invoice} with their constraints, and the default template.
   */
  static void addDunning() {
    execute(
        "add document type 7", "MERGE INTO document_type (id, name) KEY(id) VALUES (7, 'DUNNING')");
    execute(
        "add invoice.dunned_invoice_id",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS dunned_invoice_id INT NULL");
    execute(
        "add invoice.dunning_stage",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS dunning_stage SMALLINT NULL");
    execute(
        "add invoice.dunning_fee",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS dunning_fee DECIMAL(10,2) NULL");
    execute(
        "add invoice.dunning_open_amount",
        "ALTER TABLE invoice ADD COLUMN IF NOT EXISTS dunning_open_amount DECIMAL(10,2) NULL");
    execute(
        "add fk_invoice_dunned",
        "ALTER TABLE invoice ADD CONSTRAINT IF NOT EXISTS fk_invoice_dunned"
            + " FOREIGN KEY (dunned_invoice_id) REFERENCES invoice(id)");
    execute(
        "add chk_invoice_dunning",
        "ALTER TABLE invoice ADD CONSTRAINT IF NOT EXISTS chk_invoice_dunning CHECK"
            + " (dunned_invoice_id IS NULL OR (dunning_stage BETWEEN 0 AND 2"
            + " AND dunning_fee >= 0 AND dunning_open_amount IS NOT NULL))");
    execute(
        "add uq_invoice_dunning_stage",
        "CREATE UNIQUE INDEX IF NOT EXISTS uq_invoice_dunning_stage"
            + " ON invoice(dunned_invoice_id, dunning_stage)");
    execute(
        "add dunning template",
        "INSERT INTO invoice_template (name, document_type_id, html_content, is_default, blocks)"
            + " SELECT 'Standardmahnung', 7, '<!-- Dunning template -->', TRUE, '"
            + DUNNING_TEMPLATE_BLOCKS
            + "' WHERE NOT EXISTS (SELECT 1 FROM invoice_template WHERE document_type_id = 7)");
  }

  /** Customers as person or company (#119; PostgreSQL: {@code V8__customer_company.sql}). */
  static void addCustomerCompany() {
    execute(
        "add customer.customer_type",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS customer_type VARCHAR(10)"
            + " DEFAULT 'PERSON' NOT NULL");
    execute(
        "add customer.company_name",
        "ALTER TABLE customer ADD COLUMN IF NOT EXISTS company_name VARCHAR(255)");
    execute(
        "customer.first_name nullable", "ALTER TABLE customer ALTER COLUMN first_name SET NULL");
    execute("customer.last_name nullable", "ALTER TABLE customer ALTER COLUMN last_name SET NULL");
    execute(
        "add chk_customer_type",
        "ALTER TABLE customer ADD CONSTRAINT IF NOT EXISTS chk_customer_type CHECK"
            + " ((customer_type = 'PERSON' AND first_name IS NOT NULL AND last_name IS NOT NULL)"
            + " OR (customer_type = 'COMPANY' AND company_name IS NOT NULL))");
  }

  /**
   * Optional service period on recurring plans (PostgreSQL: {@code
   * V9__recurring_service_period.sql}).
   */
  static void addRecurringServicePeriod() {
    execute(
        "add recurring_plan.include_service_period",
        "ALTER TABLE recurring_plan ADD COLUMN IF NOT EXISTS include_service_period"
            + " SMALLINT NOT NULL DEFAULT 1");
  }

  /**
   * Quantities with four decimals (Prüfbericht F4; PostgreSQL: {@code
   * V10__quantity_precision.sql}). Changed only while the column still has scale 2, so a start does
   * not rebuild the table.
   */
  static void widenQuantity() {
    if (columnScale("INVOICE_ITEM", "QUANTITY") < InvoiceItem.QUANTITY_SCALE) {
      execute(
          "invoice_item.quantity DECIMAL(12,4)",
          "ALTER TABLE invoice_item ALTER COLUMN quantity SET DATA TYPE DECIMAL(12,4)");
    }
  }

  /**
   * An offer's validity in {@code offer_valid_until} (Prüfbericht F5; PostgreSQL: {@code
   * V11__offer_valid_until.sql}). Matches nothing once copied: new offers store no due date.
   */
  static void copyOfferValidity() {
    execute(
        "copy offer validity",
        "UPDATE invoice SET offer_valid_until = due_date WHERE document_type_id = 2"
            + " AND offer_valid_until IS NULL AND due_date IS NOT NULL");
  }

  /**
   * Unbilled work and time tracking (PostgreSQL: {@code V13__unbilled_items.sql}): the table, and
   * the reference of a line to the work it bills (unique: billed once).
   */
  static void addUnbilledItems() {
    execute(
        "create unbilled_item",
        """
        CREATE TABLE IF NOT EXISTS unbilled_item (
            id INT AUTO_INCREMENT PRIMARY KEY,
            customer_id INT NOT NULL,
            item_type VARCHAR(20) NOT NULL DEFAULT 'SERVICE',
            item_id INT NOT NULL DEFAULT 0,
            item_name VARCHAR(255) NOT NULL,
            item_description TEXT,
            unit VARCHAR(50),
            quantity DECIMAL(12,4) NOT NULL DEFAULT 0,
            unit_price DECIMAL(10,2) NOT NULL DEFAULT 0,
            tax_rate_percent DECIMAL(5,2) NOT NULL DEFAULT 19.00,
            work_date DATE NOT NULL,
            timer_started_at TIMESTAMP,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            CHECK (item_type IN ('ARTICLE', 'SERVICE')),
            CHECK (quantity >= 0),
            CHECK (unit_price >= 0),
            FOREIGN KEY (customer_id) REFERENCES customer(id) ON DELETE CASCADE
        )""");
    execute(
        "add invoice_item.unbilled_item_id",
        "ALTER TABLE invoice_item ADD COLUMN IF NOT EXISTS unbilled_item_id INT");
    execute(
        "add fk_invoice_item_unbilled",
        "ALTER TABLE invoice_item ADD CONSTRAINT IF NOT EXISTS fk_invoice_item_unbilled"
            + " FOREIGN KEY (unbilled_item_id) REFERENCES unbilled_item(id) ON DELETE SET NULL");
    execute(
        "add uq_invoice_item_unbilled",
        "CREATE UNIQUE INDEX IF NOT EXISTS uq_invoice_item_unbilled"
            + " ON invoice_item (unbilled_item_id)");
  }

  /** The scale of a numeric column, read from the metadata (upper-case names on H2). */
  private static int columnScale(String table, String column) {
    try (Connection connection = Database.getConnection();
        ResultSet rs = connection.getMetaData().getColumns(null, null, table, column)) {
      return rs.next() ? rs.getInt("DECIMAL_DIGITS") : InvoiceItem.QUANTITY_SCALE;
    } catch (SQLException e) {
      throw new DatabaseException("H2 migration failed: read scale of " + table + "." + column, e);
    }
  }

  /** Runs one idempotent statement; a failure stops the start. */
  private static void execute(String step, String sql) {
    try (Connection connection = Database.getConnection();
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    } catch (SQLException e) {
      throw new DatabaseException("H2 migration failed: " + step, e);
    }
  }
}
