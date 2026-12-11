package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.data.Customer;
import de.billery.data.Invoice;
import de.billery.export.BookkeepingRecords;
import de.billery.export.ExportLimitException;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import de.billery.repository.PaymentRepository.InvoicePayment;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The DATEV export (#73): a ZIP with two files in the DATEV format for the tax adviser, both read
 * by DATEV Rechnungswesen.
 *
 * <ul>
 *   <li>{@code EXTF_Buchungsstapel_<from>_<to>.csv}: the issued invoices and credit notes dated in
 *       the period and the payments received in it ({@link DatevBookings}); one file per calendar
 *       year, since DATEV takes the year of each Belegdatum from the file's header;
 *   <li>{@code EXTF_Debitoren_Kreditoren_<from>_<to>.csv}: their customers' master data, so the
 *       personal accounts carry names and addresses ({@link DatevMasterDataWriter}).
 * </ul>
 *
 * <p>The period lies within one fiscal year (DATEV takes the year of every Belegdatum from it). The
 * ZIP is built in memory: one fiscal year has at most {@code export.max-documents} documents.
 */
@Service
public class DatevExportService {

  private static final int CHUNK = 500;
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final InvoiceRepository invoices;
  private final InvoiceItemRepository items;
  private final PaymentRepository payments;
  private final CustomerRepository customers;
  private final DatevSettingsService settings;
  private final int maxDocuments;

  /**
   * The export.
   *
   * @param filename {@code DATEV-Export_<from>_<to>.zip}
   * @param content the ZIP
   * @param documentCount how many invoices and credit notes it books
   */
  public record DatevExport(String filename, byte[] content, int documentCount) {}

  /**
   * @param invoices reads the documents of the period
   * @param items reads their items in batches
   * @param payments reads the payments of the period
   * @param customers the customers of documents and payments, in batches
   * @param settings the stored settings (the company's own export)
   * @param maxDocuments most documents in one export (shared with the tax-audit export)
   */
  public DatevExportService(
      InvoiceRepository invoices,
      InvoiceItemRepository items,
      PaymentRepository payments,
      CustomerRepository customers,
      DatevSettingsService settings,
      @Value("${export.max-documents:10000}") int maxDocuments) {
    this.invoices = invoices;
    this.items = items;
    this.payments = payments;
    this.customers = customers;
    this.settings = settings;
    this.maxDocuments = maxDocuments;
  }

  /**
   * The export with the company's stored settings (Einstellungen → Steuerberater (DATEV)).
   *
   * @param from first document and payment date
   * @param to last document and payment date
   * @return the ZIP
   * @throws BadRequestException (400) without consultant / client number, or as {@link #export}
   */
  public DatevExport export(LocalDate from, LocalDate to) {
    return export(settings.get(), from, to);
  }

  /**
   * The export with the given settings (a tax adviser's entries on a share link, never stored).
   *
   * @param config checked settings; consultant and client number are required
   * @param from first document and payment date
   * @param to last document and payment date
   * @return the ZIP
   * @throws BadRequestException (400) without consultant / client number, for a period beyond one
   *     fiscal year, a document number DATEV refuses or a customer id too large for the account
   * @throws ExportLimitException (413) for too many documents
   */
  public DatevExport export(DatevSettingsDto config, LocalDate from, LocalDate to) {
    if (from.isAfter(to)) {
      throw new BadRequestException(ErrorCode.EXPORT_PERIOD_INVALID.with());
    }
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
    // payments count against the same limit, checked before they are loaded
    int paymentCount = payments.countInvoicePaymentsBetween(from, to);
    if (documents.size() + paymentCount > maxDocuments) {
      throw new ExportLimitException(
          ErrorCode.EXPORT_TOO_MANY_DOCUMENTS.with(
              "count", documents.size() + paymentCount, "max", maxDocuments));
    }
    List<InvoicePayment> received = payments.findInvoicePaymentsBetween(from, to);
    Map<Integer, Customer> byId = customersOf(documents, received);
    DatevBookings bookings = new DatevBookings(config, byId);
    List<DatevBatchWriter.Booking> lines = new ArrayList<>();
    for (int i = 0; i < documents.size(); i += CHUNK) {
      List<Invoice> chunk = documents.subList(i, Math.min(i + CHUNK, documents.size()));
      lines.addAll(
          bookings.ofDocuments(
              chunk, items.findGroupedByInvoiceIds(chunk.stream().map(Invoice::getId).toList())));
    }
    lines.addAll(bookings.ofPayments(received));
    List<DatevMasterDataWriter.Account> accounts =
        byId.values().stream()
            .map(c -> new DatevMasterDataWriter.Account(bookings.personalAccount(c.getId()), c))
            .toList();
    LocalDateTime now = LocalDateTime.now();
    String period = from + "_" + to;
    Map<String, byte[]> files = new TreeMap<>();
    // DATEV takes the year of every Belegdatum (DDMM) from the header, so a Buchungsstapel stays
    // within one calendar year: a fiscal year from March gets two (checker error 109).
    for (int year = from.getYear(); year <= to.getYear(); year++) {
      LocalDate start = year == from.getYear() ? from : LocalDate.of(year, 1, 1);
      LocalDate end = year == to.getYear() ? to : LocalDate.of(year, 12, 31);
      int inYear = year;
      List<DatevBatchWriter.Booking> ofYear =
          lines.stream().filter(b -> b.date().getYear() == inYear).toList();
      if (ofYear.isEmpty() && (year > from.getYear() || !lines.isEmpty())) {
        continue; // a year without bookings gets no file; a period without any gets one, empty
      }
      files.put(
          "EXTF_Buchungsstapel_" + start + "_" + end + ".csv",
          DatevBatchWriter.write(config, fiscalYearStart, start, end, now, ofYear));
    }
    files.put(
        "EXTF_Debitoren_Kreditoren_" + period + ".csv",
        DatevMasterDataWriter.write(config, fiscalYearStart, now, accounts));
    return new DatevExport("DATEV-Export_" + period + ".zip", zip(files), documents.size());
  }

  /** First day of the fiscal year that contains {@code day}. */
  static LocalDate fiscalYearStart(LocalDate day, int startMonth) {
    LocalDate start = LocalDate.of(day.getYear(), startMonth, 1);
    return start.isAfter(day) ? start.minusYears(1) : start;
  }

  /** The customers of the documents and payments, by id, in the order of their accounts. */
  private Map<Integer, Customer> customersOf(List<Invoice> documents, List<InvoicePayment> paid) {
    Set<Integer> ids = new LinkedHashSet<>();
    documents.forEach(doc -> ids.add(doc.getCustomerId()));
    paid.forEach(p -> ids.add(p.customerId()));
    List<Integer> all = ids.stream().sorted().toList();
    Map<Integer, Customer> byId = new TreeMap<>();
    for (int i = 0; i < all.size(); i += CHUNK) {
      customers
          .findByIds(all.subList(i, Math.min(i + CHUNK, all.size())))
          .forEach(c -> byId.put(c.getId(), c));
    }
    return byId;
  }

  private static byte[] zip(Map<String, byte[]> files) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (String name : files.keySet().stream().sorted().toList()) {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(files.get(name));
        zip.closeEntry();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }
}
