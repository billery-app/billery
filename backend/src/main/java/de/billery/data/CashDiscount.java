package de.billery.data;

import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Cash discount (Skonto, #142): percentage and days from the invoice date. Configured as a company
 * default on {@link Owner}, overridden or explicitly disabled per {@link Customer} (percent 0 with
 * empty days means "none" and wins over the company default), and frozen on an {@link Invoice} when
 * it is issued.
 *
 * @param percent discount percentage (strictly positive, at most 100)
 * @param days number of days from the invoice date (strictly positive)
 */
public record CashDiscount(BigDecimal percent, int days) {

  private static final DateTimeFormatter GERMAN_DATE =
      DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN);

  /**
   * Builds a cash discount when both values are present and positive.
   *
   * @param percent discount percentage, or {@code null}
   * @param days days from invoice date, or {@code null}
   * @return the discount, or {@code null} when incomplete or not positive
   */
  public static CashDiscount from(BigDecimal percent, Integer days) {
    if (percent == null || days == null || percent.signum() <= 0 || days <= 0) {
      return null;
    }
    return new CashDiscount(percent, days);
  }

  /**
   * Whether the stored customer fields explicitly disable Skonto ("none": 0 percent without days).
   *
   * @param percent customer Skonto percentage, or {@code null}
   * @param days customer Skonto days, or {@code null}
   * @return {@code true} when Skonto is explicitly disabled for this customer
   */
  public static boolean isExplicitlyNone(BigDecimal percent, Integer days) {
    return percent != null && percent.signum() == 0 && days == null;
  }

  /**
   * Resolves the effective Skonto for a customer: an explicit "none" on the customer suppresses the
   * company default; a positive customer Skonto wins over the company default; otherwise the
   * company default applies.
   *
   * @param customer the customer, may be {@code null}
   * @param owner the company data, may be {@code null}
   * @return the effective Skonto, or {@code null} when disabled or neither defines one
   */
  public static CashDiscount resolve(Customer customer, Owner owner) {
    if (customer != null) {
      if (isExplicitlyNone(customer.getCashDiscountPercent(), customer.getCashDiscountDays())) {
        return null;
      }
      CashDiscount own = from(customer.getCashDiscountPercent(), customer.getCashDiscountDays());
      if (own != null) {
        return own;
      }
    }
    return owner == null ? null : from(owner.getCashDiscountPercent(), owner.getCashDiscountDays());
  }

  /**
   * Resolves the Skonto to show on a document: only invoice types carry Skonto (never offers, cost
   * calculations, credit notes or dunnings). Issued invoices use their frozen Skonto exclusively;
   * drafts resolve from the customer and company default (respecting an explicit "none").
   *
   * @param invoice the document
   * @param customer the customer
   * @param owner the company data
   * @return the Skonto to render, or {@code null} for none
   */
  public static CashDiscount forRender(Invoice invoice, Customer customer, Owner owner) {
    if (invoice == null || !DocumentType.isInvoice(invoice.getDocumentTypeId())) {
      return null;
    }
    CashDiscount frozen = invoice.getCashDiscount();
    if (frozen != null) {
      return frozen;
    }
    if (invoice.getDocumentStatusId() == DocumentStatus.DRAFT) {
      return resolve(customer, owner);
    }
    return null;
  }

  /**
   * The percentage for German document text (e.g. {@code "2"}, {@code "2,5"}, {@code "2,25"}).
   *
   * @return formatted percentage with German decimal comma
   */
  public String formatPercent() {
    BigDecimal normalized = percent.stripTrailingZeros();
    if (normalized.scale() < 0) {
      normalized = normalized.setScale(0);
    }
    return normalized.toPlainString().replace('.', ',');
  }

  /**
   * The Skonto deadline ({@code invoiceDate + days}) formatted as {@code dd.MM.yyyy}.
   *
   * @param invoiceDateIso the invoice date in ISO format, or empty / {@code null}
   * @return formatted German date, or empty when the invoice date is missing or invalid
   */
  public String deadline(String invoiceDateIso) {
    if (invoiceDateIso == null || invoiceDateIso.isBlank()) {
      return "";
    }
    try {
      return GERMAN_DATE.format(LocalDate.parse(invoiceDateIso).plusDays(days));
    } catch (DateTimeParseException e) {
      return "";
    }
  }

  /**
   * A complete German payment notice for templates ({@code {{skonto_hinweis}}}), or empty when the
   * deadline cannot be computed. Mirrors {@code formatSkontoNotice} in the frontend.
   *
   * @param invoiceDateIso the invoice date in ISO format, or empty / {@code null}
   * @return e.g. {@code "Bei Zahlung bis 11.03.2026 gewähren wir 2 % Skonto."}, or empty
   */
  public String notice(String invoiceDateIso) {
    String date = deadline(invoiceDateIso);
    if (date.isEmpty()) {
      return "";
    }
    return "Bei Zahlung bis " + date + " gewähren wir " + formatPercent() + " % Skonto.";
  }

  /**
   * The XRechnung 3.0 BR-DE-18 structured segment for BT-20 (payment terms): {@code
   * #SKONTO#TAGE=10#PROZENT=2.00#}.
   *
   * @return the structured Skonto line
   */
  public String xrechnungSegment() {
    String pct = percent.setScale(2, RoundingMode.HALF_UP).toPlainString();
    return "#SKONTO#TAGE=" + days + "#PROZENT=" + pct + "#";
  }
}
