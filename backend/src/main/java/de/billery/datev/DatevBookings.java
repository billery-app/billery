package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.error.BadRequestException;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.data.PartySnapshot;
import de.billery.document.DocumentType;
import de.billery.repository.PaymentRepository.InvoicePayment;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The bookings of a DATEV export (#73).
 *
 * <ul>
 *   <li>An invoice or credit note: per VAT group the gross amount from the customer's personal
 *       account (customer id + 10^Sachkontenlänge, Debitor) to the revenue account of its tax case;
 *       DATEV's automatic revenue accounts derive the VAT. A credit note is the same booking with
 *       Generalumkehr.
 *   <li>A payment: the amount from the bank account to the customer's personal account, with the
 *       invoice's number in Belegfeld 1, so DATEV clears the open item; a reversal the other way.
 * </ul>
 */
final class DatevBookings {

  /** Belegfeld 1: up to 36 of these characters (DATEV's format description). */
  static final Pattern DOCUMENT_NUMBER = Pattern.compile("[A-Za-z0-9_$&%*+\\-/]{1,36}");

  private static final BigDecimal NINETEEN = new BigDecimal("19");
  private static final BigDecimal SEVEN = new BigDecimal("7");

  private final DatevSettingsDto config;
  private final long accountBase;
  private final Map<Integer, Customer> customers;

  /**
   * @param config the checked settings
   * @param customers the customers of the export by id (names of documents without a snapshot)
   */
  DatevBookings(DatevSettingsDto config, Map<Integer, Customer> customers) {
    this.config = config;
    this.accountBase = (long) Math.pow(10, config.accountLength());
    this.customers = customers;
  }

  /**
   * The personal account (Debitor) of a customer: one digit longer than the G/L accounts and below
   * DATEV's range of creditors (7 × 10^Sachkontenlänge).
   *
   * @throws BadRequestException for a customer id too large for that range
   */
  long personalAccount(int customerId) {
    long account = accountBase + customerId;
    if (account >= 7 * accountBase) {
      throw new BadRequestException(
          DatevErrorCode.DATEV_CUSTOMER_NUMBER.with(
              "customer", customerId, "digits", config.accountLength() + 1));
    }
    return account;
  }

  /** The bookings of issued invoices and credit notes; {@code items} holds their items by id. */
  List<DatevBatchWriter.Booking> ofDocuments(
      List<Invoice> documents, Map<Integer, List<InvoiceItem>> items) {
    List<DatevBatchWriter.Booking> bookings = new ArrayList<>();
    for (Invoice doc : documents) {
      String number = checkedNumber(doc.getDocumentNumber());
      long account = personalAccount(doc.getCustomerId());
      TaxTreatment treatment = TaxTreatment.parse(doc.getTaxTreatment());
      VatBreakdown vat =
          VatCalculator.calculate(items.getOrDefault(doc.getId(), List.of()), treatment);
      String name = buyerName(doc);
      for (VatBreakdown.Group group : vat.groups()) {
        BigDecimal gross = group.net().add(group.tax());
        if (gross.signum() == 0) {
          continue;
        }
        bookings.add(
            new DatevBatchWriter.Booking(
                gross.abs(),
                gross.signum() > 0,
                account,
                Long.parseLong(revenueAccount(config, treatment, group.ratePercent(), number)),
                LocalDate.parse(doc.getInvoiceDate()),
                number,
                name,
                doc.getDocumentTypeId() == DocumentType.CREDIT_NOTE));
      }
    }
    return bookings;
  }

  /** The bookings of payments: bank account to the customer, by the invoice's number. */
  List<DatevBatchWriter.Booking> ofPayments(List<InvoicePayment> payments) {
    long bank = Long.parseLong(config.bankAccount());
    List<DatevBatchWriter.Booking> bookings = new ArrayList<>();
    for (InvoicePayment payment : payments) {
      if (payment.amount().signum() == 0) {
        continue;
      }
      Customer customer = customers.get(payment.customerId());
      bookings.add(
          new DatevBatchWriter.Booking(
              payment.amount().abs(),
              payment.amount().signum() > 0,
              bank,
              personalAccount(payment.customerId()),
              payment.paymentDate(),
              checkedNumber(payment.documentNumber()),
              "Zahlung " + (customer == null ? "" : customer.getDisplayName()),
              false));
    }
    return bookings;
  }

  /** The revenue account of a tax case and rate. */
  static String revenueAccount(
      DatevSettingsDto config, TaxTreatment treatment, BigDecimal ratePercent, String number) {
    return switch (treatment) {
      case SMALL_BUSINESS -> config.revenueSmallBusiness();
      case REVERSE_CHARGE -> config.revenueReverseCharge();
      case TAX_EXEMPT -> config.revenueTaxExempt();
      case STANDARD -> {
        BigDecimal rate = VatCalculator.rate(ratePercent);
        if (rate.compareTo(NINETEEN) == 0) {
          yield config.revenueStandard19();
        }
        if (rate.compareTo(SEVEN) == 0) {
          yield config.revenueStandard7();
        }
        throw new BadRequestException(
            DatevErrorCode.DATEV_TAX_RATE.with(
                "rate", rate.stripTrailingZeros(), "number", number));
      }
    };
  }

  /** A document number DATEV takes in Belegfeld 1, else a clear refusal. */
  private static String checkedNumber(String number) {
    if (number == null || !DOCUMENT_NUMBER.matcher(number).matches()) {
      throw new BadRequestException(DatevErrorCode.DATEV_DOCUMENT_NUMBER.with("number", number));
    }
    return number;
  }

  /** The buyer as on the document (party snapshot), else the customer's current name. */
  private String buyerName(Invoice doc) {
    PartySnapshot parties = PartySnapshot.fromJson(doc.getPartySnapshot());
    if (parties != null && parties.buyer() != null && !isBlank(parties.buyer().name())) {
      return parties.buyer().name();
    }
    Customer customer = customers.get(doc.getCustomerId());
    return customer == null ? "" : customer.getDisplayName();
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
