package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.data.PartySnapshot;
import de.billery.document.DocumentType;
import de.billery.export.BookkeepingRecords;
import de.billery.export.ExportLimitException;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.tax.TaxTreatment;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The DATEV export (#73): the issued invoices and credit notes of a period as a DATEV
 * "Buchungsstapel" for the tax adviser. One booking per document and VAT group: the gross amount is
 * debited to the customer's personal account (customer id + 10^Sachkontenlänge) and credited to the
 * revenue account of the tax case; DATEV's automatic revenue accounts derive the VAT. A credit note
 * is the same booking with Generalumkehr. Payments are not exported (yet).
 *
 * <p>The period lies within one fiscal year (DATEV takes the year of every Belegdatum from it). The
 * file is built in memory: one fiscal year at most {@code export.max-documents} documents.
 */
@Service
public class DatevExportService {

  /** Belegfeld 1: up to 36 of these characters (DATEV's format description). */
  static final Pattern DOCUMENT_NUMBER = Pattern.compile("[A-Za-z0-9_$&%*+\\-/]{1,36}");

  private static final int CHUNK = 500;
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final CustomerRepository customers;
  private final DatevSettingsService settings;
  private final int maxDocuments;

  /** The file and how many documents it books. */
  public record DatevFile(String filename, byte[] content, int documentCount) {}

  /**
   * @param invoices reads the documents of the period
   * @param items reads their items in batches
   * @param customers names the customer where a document has no party snapshot
   * @param settings consultant, client, accounts
   * @param maxDocuments most documents in one export (shared with the tax-audit export)
   */
  public DatevExportService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      CustomerRepository customers,
      DatevSettingsService settings,
      @Value("${export.max-documents:10000}") int maxDocuments) {
    this.invoices = invoices;
    this.items = items;
    this.customers = customers;
    this.settings = settings;
    this.maxDocuments = maxDocuments;
  }

  /**
   * Builds the Buchungsstapel of a period.
   *
   * @param from first document date
   * @param to last document date
   * @return the file, named {@code EXTF_Buchungsstapel_<from>_<to>.csv}
   * @throws BadRequestException (400) without consultant / client number, for a period beyond one
   *     fiscal year, a document number DATEV refuses or a customer id too large for the account
   * @throws ExportLimitException (413) for too many documents
   */
  public DatevFile export(LocalDate from, LocalDate to) {
    if (from.isAfter(to)) {
      throw new BadRequestException(ErrorCode.EXPORT_PERIOD_INVALID.with());
    }
    DatevSettingsDto config = settings.get();
    if (config.consultantNumber() == null || config.clientNumber() == null) {
      throw new BadRequestException(DatevErrorCode.DATEV_SETTINGS_MISSING.with());
    }
    LocalDate fiscalYearStart = fiscalYearStart(from, config.fiscalYearStartMonth());
    LocalDate fiscalYearEnd = fiscalYearStart.plusYears(1).minusDays(1);
    if (to.isAfter(fiscalYearEnd)) {
      throw new BadRequestException(
          DatevErrorCode.DATEV_PERIOD.with(
              "start",
              fiscalYearStart.format(GERMAN_DATE),
              "end",
              fiscalYearEnd.format(GERMAN_DATE)));
    }
    List<Invoice> documents = BookkeepingRecords.issuedIn(invoices, from, to);
    if (documents.size() > maxDocuments) {
      throw new ExportLimitException(
          ErrorCode.EXPORT_TOO_MANY_DOCUMENTS.with("count", documents.size(), "max", maxDocuments));
    }
    List<DatevBatchWriter.Booking> bookings = bookings(documents, config);
    byte[] content =
        DatevBatchWriter.write(config, fiscalYearStart, from, to, LocalDateTime.now(), bookings);
    return new DatevFile(
        "EXTF_Buchungsstapel_" + from + "_" + to + ".csv", content, documents.size());
  }

  /** First day of the fiscal year that contains {@code day}. */
  static LocalDate fiscalYearStart(LocalDate day, int startMonth) {
    LocalDate start = LocalDate.of(day.getYear(), startMonth, 1);
    return start.isAfter(day) ? start.minusYears(1) : start;
  }

  private List<DatevBatchWriter.Booking> bookings(
      List<Invoice> documents, DatevSettingsDto config) {
    long accountBase = (long) Math.pow(10, config.accountLength());
    Map<Integer, String> names = customerNames(documents);
    List<DatevBatchWriter.Booking> bookings = new ArrayList<>();
    for (int i = 0; i < documents.size(); i += CHUNK) {
      List<Invoice> chunk = documents.subList(i, Math.min(i + CHUNK, documents.size()));
      Map<Integer, List<InvoiceItem>> itemsById =
          items.findGroupedByInvoiceIds(chunk.stream().map(Invoice::getId).toList());
      for (Invoice doc : chunk) {
        String number = doc.getDocumentNumber();
        if (!DOCUMENT_NUMBER.matcher(number).matches()) {
          throw new BadRequestException(
              DatevErrorCode.DATEV_DOCUMENT_NUMBER.with("number", number));
        }
        long account = accountBase + doc.getCustomerId();
        if (account >= 7 * accountBase) {
          throw new BadRequestException(
              DatevErrorCode.DATEV_CUSTOMER_NUMBER.with(
                  "customer", doc.getCustomerId(), "digits", config.accountLength() + 1));
        }
        TaxTreatment treatment = TaxTreatment.parse(doc.getTaxTreatment());
        VatBreakdown vat =
            VatCalculator.calculate(itemsById.getOrDefault(doc.getId(), List.of()), treatment);
        String name = buyerName(doc, names);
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
                  revenueAccount(config, treatment, group.ratePercent(), number),
                  LocalDate.parse(doc.getInvoiceDate()),
                  number,
                  name,
                  doc.getDocumentTypeId() == DocumentType.CREDIT_NOTE));
        }
      }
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
        if (rate.compareTo(new BigDecimal("19")) == 0) {
          yield config.revenueStandard19();
        }
        if (rate.compareTo(new BigDecimal("7")) == 0) {
          yield config.revenueStandard7();
        }
        throw new BadRequestException(
            DatevErrorCode.DATEV_TAX_RATE.with(
                "rate", rate.stripTrailingZeros(), "number", number));
      }
    };
  }

  /** The buyer as on the document (party snapshot), else the customer's current name. */
  private static String buyerName(Invoice doc, Map<Integer, String> names) {
    PartySnapshot parties = PartySnapshot.fromJson(doc.getPartySnapshot());
    if (parties != null && parties.buyer() != null && !isBlank(parties.buyer().name())) {
      return parties.buyer().name();
    }
    return names.getOrDefault(doc.getCustomerId(), "");
  }

  /** Names of the customers of documents without a party snapshot, loaded in batches. */
  private Map<Integer, String> customerNames(List<Invoice> documents) {
    Set<Integer> ids = new LinkedHashSet<>();
    for (Invoice doc : documents) {
      PartySnapshot parties = PartySnapshot.fromJson(doc.getPartySnapshot());
      if (parties == null || parties.buyer() == null || isBlank(parties.buyer().name())) {
        ids.add(doc.getCustomerId());
      }
    }
    Map<Integer, String> names = new HashMap<>();
    List<Integer> all = List.copyOf(ids);
    for (int i = 0; i < all.size(); i += CHUNK) {
      for (Customer c : customers.findByIds(all.subList(i, Math.min(i + CHUNK, all.size())))) {
        names.put(c.getId(), (blank(c.getFirstName()) + " " + blank(c.getLastName())).strip());
      }
    }
    return names;
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static String blank(String value) {
    return value == null ? "" : value;
  }
}
