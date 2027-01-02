package de.billery.export;

import de.billery.api.error.ErrorCode;
import de.billery.data.Invoice;
import de.billery.data.InvoiceItem;
import de.billery.data.Payment;
import de.billery.document.DocumentPdfService;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.document.DocumentType;
import de.billery.einvoice.EInvoiceService;
import de.billery.repository.CustomerRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PaymentRepository;
import de.billery.tax.VatBreakdown;
import de.billery.tax.VatCalculator;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Data export for a tax audit (Datenzugriff nach §147 Abs. 6 AO, "Z3"): every issued invoice and
 * credit note of a period with its lines, payments and audit trail, as a ZIP file.
 *
 * <p>Contents:
 *
 * <ul>
 *   <li>{@code belege.csv}, {@code positionen.csv}, {@code zahlungen.csv}, {@code historie.csv},
 *       {@code kunden.csv}: semicolon-separated, UTF-8, decimal comma, dates {@code DD.MM.YYYY}.
 *   <li>{@code index.xml}: table description following the GDPdU description standard
 *       (gdpdu-01-09-2004.dtd), which audit software such as IDEA reads to import the CSV files.
 *   <li>{@code dokumente/}: the PDF of each document from its frozen snapshot and, where the master
 *       data allows, its XRechnung (optional, can be slow for many documents).
 * </ul>
 *
 * <p>The period selects documents by their document date. Drafts, offers and cost calculations are
 * not business records and are not exported.
 */
@Service
public class GobdExportService {

  /** Documents per batch query while the tables are written. */
  private static final int CHUNK = 500;

  private final InvoiceRepository invoiceRepository;
  private final InvoiceItemRepository invoiceItems;
  private final PaymentRepository paymentRepository;
  private final DocumentHistoryRepository historyRepository;
  private final CustomerRepository customerRepository;
  private final DocumentStrategyRegistry registry = new DocumentStrategyRegistry();
  private final EInvoiceService eInvoiceService;
  private final DocumentPdfService documentPdfService;
  private final ExportRuns runs;

  private int maxDocuments = 10_000;
  private int maxDocumentsWithFiles = 5_000;
  private int maxPeriodDays = 3_660;

  /**
   * Creates the service.
   *
   * @param invoiceRepository reads the documents and their line items
   * @param invoiceItems the line items of the documents
   * @param paymentRepository reads the payments
   * @param historyRepository reads the audit trail
   * @param customerRepository reads the customer master data
   * @param eInvoiceService produces the XRechnung of each document
   * @param documentPdfService renders the PDF of each document (ZUGFeRD where possible)
   * @param runs slots, snapshot, export lock and the shared limits of every streamed export
   */
  public GobdExportService(
      InvoiceRepository invoiceRepository,
      InvoiceItemRepository invoiceItems,
      PaymentRepository paymentRepository,
      DocumentHistoryRepository historyRepository,
      CustomerRepository customerRepository,
      EInvoiceService eInvoiceService,
      DocumentPdfService documentPdfService,
      ExportRuns runs) {
    this.invoiceRepository = invoiceRepository;
    this.invoiceItems = invoiceItems;
    this.paymentRepository = paymentRepository;
    this.historyRepository = historyRepository;
    this.customerRepository = customerRepository;
    this.eInvoiceService = eInvoiceService;
    this.documentPdfService = documentPdfService;
    this.runs = runs;
  }

  /**
   * Sets the limits that keep one export from exhausting the database, CPU and the client's
   * patience. Spring injects the values from {@code export.*} (see application.properties); without
   * Spring the defaults above apply. The ZIP itself is streamed, so no limit protects the heap.
   *
   * @param maxDocuments most documents in one export
   * @param maxDocumentsWithFiles most documents when PDFs and XRechnungs are rendered as well
   * @param maxOutputBytes largest ZIP one export may send; beyond it the export breaks off (the
   *     size is only known while streaming, so this cannot answer 413 any more)
   * @param maxPeriodDays longest period between {@code from} and {@code to}, in days
   * @param maxConcurrentExports exports that may run at the same time on this instance; each tenant
   *     has at most one of them, so one tenant cannot take every slot (while streaming, a slow
   *     client holds its slot)
   * @param maxDurationMinutes longest time one export may take from {@link #prepare} on, transfer
   *     included; also the timeout of its database transaction (every query gets the remaining
   *     time). A client that stops reading keeps only the sender thread ({@link ExportSender}),
   *     never the snapshot, the connection or the slot, beyond it
   */
  @Autowired
  public void configureLimits(
      @Value("${export.max-documents:10000}") int maxDocuments,
      @Value("${export.max-documents-with-files:5000}") int maxDocumentsWithFiles,
      @Value("${export.max-output-bytes:1073741824}") long maxOutputBytes,
      @Value("${export.max-period-days:3660}") int maxPeriodDays,
      @Value("${export.max-concurrent:2}") int maxConcurrentExports,
      @Value("${export.max-duration-minutes:30}") int maxDurationMinutes) {
    this.maxDocuments = maxDocuments;
    this.maxDocumentsWithFiles = maxDocumentsWithFiles;
    this.maxPeriodDays = maxPeriodDays;
    // the limits every streamed export shares (the company export too)
    runs.configure(maxOutputBytes, maxConcurrentExports, Duration.ofMinutes(maxDurationMinutes));
  }

  /**
   * Sets the time limit of the next exports more finely than {@link #configureLimits} (whole
   * minutes, as configured); used by tests that need a limit of seconds.
   *
   * @param maxDuration longest time one export may take from {@link #prepare} on, transfer included
   */
  public void limitDuration(Duration maxDuration) {
    runs.limitDuration(maxDuration);
  }

  /**
   * Checks the request and takes an export slot, before anything is sent: a refusal still answers
   * with a proper status (413 / 429). The returned export holds the slot until it is closed.
   *
   * <p>The export reads in one read-only {@code REPEATABLE READ} transaction from here until {@link
   * PreparedExport#close()}, so documents, sums, payments, history and PDFs are one consistent
   * state even while others keep working. Prepare, write and close on the same thread (the
   * transaction is bound to it).
   *
   * @param from first document date (inclusive)
   * @param to last document date (inclusive)
   * @param includeDocuments also add the PDF and XRechnung of every document
   * @return the export, ready to be written; always close it
   * @throws ExportLimitException if the period or the document count exceeds a limit
   * @throws ExportBusyException if this tenant already exports, or all export slots are taken
   */
  public PreparedExport prepare(LocalDate from, LocalDate to, boolean includeDocuments) {
    if (from.plusDays(maxPeriodDays).isBefore(to)) {
      throw new ExportLimitException(ErrorCode.EXPORT_PERIOD_TOO_LONG.with("max", maxPeriodDays));
    }
    ZipExportRun run = runs.start("GoBD export");
    try {
      List<Invoice> documents = documentsIn(from, to);
      checkDocumentCount(documents.size(), includeDocuments);
      return new PreparedExport(run, from, to, includeDocuments, documents);
    } catch (RuntimeException e) {
      run.close();
      throw e;
    }
  }

  /**
   * One checked export that holds an export slot until {@link #close()}. {@link #writeTo} streams
   * the ZIP: only one document's files and one chunk of rows are in memory at a time.
   */
  public final class PreparedExport implements AutoCloseable {
    private final ZipExportRun run;
    private final LocalDate from;
    private final LocalDate to;
    private final boolean includeDocuments;
    private final List<Invoice> documents;

    private PreparedExport(
        ZipExportRun run,
        LocalDate from,
        LocalDate to,
        boolean includeDocuments,
        List<Invoice> documents) {
      this.run = run;
      this.from = from;
      this.to = to;
      this.includeDocuments = includeDocuments;
      this.documents = documents;
    }

    /**
     * How many documents the export contains (issued invoices and credit notes of the period).
     *
     * @return the number checked against the limits in {@link #prepare}
     */
    public int documentCount() {
      return documents.size();
    }

    /**
     * Writes the ZIP to {@code out} as it is produced. If anything fails on the way, the ZIP is
     * left without its central directory: a cut-off export is never a readable, seemingly complete
     * archive (the export must stay complete). {@code out} is not closed.
     *
     * @param out where the ZIP goes (the HTTP response)
     * @throws IOException if writing fails (e.g. the client went away)
     * @throws ExportLimitException if the ZIP grows beyond the output limit or takes longer than
     *     allowed (it breaks off)
     */
    public void writeTo(OutputStream out) throws IOException {
      run.writeTo(out, this::writeGobd);
    }

    private void writeGobd(ZipOutputStream zip) throws IOException {
      writeTables(zip, documents);
      put(zip, "index.xml", GobdIndex.xml(from, to).getBytes(StandardCharsets.UTF_8));
      if (includeDocuments) {
        addDocuments(zip, documents);
      }
    }

    /**
     * Streams both archives and the history on the request thread in this run's snapshot. Only the
     * outer ZIP owns the sender, deadline and size guard.
     */
    public void writePackage(OutputStream out, ProcedureDocument procedure) throws IOException {
      run.writeTo(
          out,
          zip -> {
            new AuditPackage(from, to, procedure).write(zip, this::writeGobd);
            history(zip, "Änderungsprotokoll_" + from + "_" + to + ".csv", documents);
          });
    }

    /**
     * Ends the snapshot, releases the export slot and the export lock, then waits until the sender
     * is done with the client's stream (once). Call it on the thread that prepared the export.
     */
    @Override
    public void close() {
      run.close();
    }
  }

  /** Effective GoBD limits for the procedure documentation. */
  public ExportLimits limits() {
    return runs.limits(maxDocuments, maxDocumentsWithFiles, maxPeriodDays);
  }

  private void checkDocumentCount(int count, boolean includeDocuments) {
    if (count > maxDocuments) {
      throw new ExportLimitException(
          ErrorCode.EXPORT_TOO_MANY_DOCUMENTS.with("count", count, "max", maxDocuments));
    }
    if (includeDocuments && count > maxDocumentsWithFiles) {
      throw new ExportLimitException(
          ErrorCode.EXPORT_TOO_MANY_WITH_FILES.with("count", count, "max", maxDocumentsWithFiles));
    }
  }

  /**
   * Writes the five CSV tables, one pass over the documents each, in chunks of {@link #CHUNK}
   * documents with one query per chunk where the repositories offer it.
   */
  private void writeTables(ZipOutputStream zip, List<Invoice> documents) throws IOException {
    Map<Integer, String> numbers = new HashMap<>();
    documents.forEach(d -> numbers.put(d.getId(), d.getDocumentNumber()));
    Set<Integer> customerIds = new LinkedHashSet<>();

    table(
        zip,
        "belege.csv",
        new String[] {
          "Beleg_ID",
          "Belegart",
          "Belegnummer",
          "Status",
          "Belegdatum",
          "Faellig",
          "Leistungsbeginn",
          "Leistungsende",
          "Kunden_ID",
          "Netto",
          "Steuer",
          "Brutto",
          "Bezahlt",
          "Besteuerung",
          "Befreiungsgrund",
          "Storno_zu"
        },
        out -> {
          for (List<Invoice> chunk : chunks(documents)) {
            List<Integer> ids = ids(chunk);
            Map<Integer, List<InvoiceItem>> items = invoiceItems.findGroupedByInvoiceIds(ids);
            Map<Integer, BigDecimal> paid = paymentRepository.sumsByInvoiceIds(ids);
            for (Invoice doc : chunk) {
              VatBreakdown vat =
                  VatCalculator.receivable(doc, items.getOrDefault(doc.getId(), List.of()));
              String cancels =
                  doc.getCancelsInvoiceId() > 0
                      ? numbers.computeIfAbsent(doc.getCancelsInvoiceId(), this::numberOf)
                      : "";
              GobdCsv.row(
                  out,
                  String.valueOf(doc.getId()),
                  doc.getBilling() != null && doc.getCancelsInvoiceId() == 0
                      ? doc.getBilling().title()
                      : registry.getStrategy(doc.getDocumentTypeId()).getDisplayName(),
                  doc.getDocumentNumber(),
                  statusName(doc.getDocumentStatusId()),
                  GobdCsv.date(doc.getInvoiceDate()),
                  GobdCsv.date(doc.getDueDate()),
                  GobdCsv.date(doc.getWorkStartDate()),
                  GobdCsv.date(doc.getWorkEndDate()),
                  String.valueOf(doc.getCustomerId()),
                  GobdCsv.decimal(vat.net()),
                  GobdCsv.decimal(vat.tax()),
                  GobdCsv.decimal(vat.gross()),
                  GobdCsv.decimal(paid.getOrDefault(doc.getId(), BigDecimal.ZERO)),
                  doc.getTaxTreatment(),
                  doc.getTaxExemptionReason(),
                  cancels);
              customerIds.add(doc.getCustomerId());
            }
          }
        });

    table(
        zip,
        "positionen.csv",
        new String[] {
          "Belegnummer",
          "Position",
          "Uebergeordnete_Position",
          "Art",
          "Bezeichnung",
          "Beschreibung",
          "Menge",
          "Einheit",
          "Einzelpreis",
          "Netto",
          "Steuersatz"
        },
        out -> {
          for (List<Invoice> chunk : chunks(documents)) {
            Map<Integer, List<InvoiceItem>> items =
                invoiceItems.findGroupedByInvoiceIds(ids(chunk));
            for (Invoice doc : chunk) {
              addItems(
                  out, doc.getDocumentNumber(), items.get(doc.getId()), "", new AtomicInteger());
            }
          }
        });

    table(
        zip,
        "zahlungen.csv",
        new String[] {
          "Zahlung_ID",
          "Belegnummer",
          "Datum",
          "Betrag",
          "Zahlungsart",
          "Referenz",
          "Notiz",
          "Storno_von_Zahlung"
        },
        out -> {
          for (Invoice doc : documents) {
            for (Payment p : paymentRepository.findByInvoiceId(doc.getId())) {
              GobdCsv.row(
                  out,
                  String.valueOf(p.id()),
                  doc.getDocumentNumber(),
                  GobdCsv.date(p.paymentDate().toString()),
                  GobdCsv.decimal(p.amount()),
                  p.paymentMethod(),
                  p.reference(),
                  p.notes(),
                  p.reversesPaymentId() == null ? "" : String.valueOf(p.reversesPaymentId()));
            }
          }
        });

    history(zip, "historie.csv", documents);

    table(
        zip,
        "kunden.csv",
        GobdCustomerTable.HEADER,
        out -> GobdCustomerTable.write(out, customerRepository, customerIds));
  }

  /** The standalone log and the indexed table share their header and row encoding. */
  private void history(ZipOutputStream zip, String name, List<Invoice> docs) throws IOException {
    table(
        zip,
        name,
        new String[] {"Eintrag_ID", "Belegnummer", "Zeitpunkt", "Aktion", "Details"},
        out -> AuditPackage.rows(out, docs, historyRepository));
  }

  /** Writes the rows of one CSV table. */
  @FunctionalInterface
  private interface TableRows {
    void write(Writer out) throws IOException;
  }

  /** Writes one CSV table as a ZIP entry, header first, without collecting it in memory. */
  private static void table(ZipOutputStream zip, String name, String[] header, TableRows rows)
      throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    // Not closed: closing the writer would close the ZIP stream.
    Writer out = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
    GobdCsv.row(out, header);
    rows.write(out);
    out.flush();
    zip.closeEntry();
  }

  private static List<List<Invoice>> chunks(List<Invoice> documents) {
    List<List<Invoice>> result = new ArrayList<>();
    for (int i = 0; i < documents.size(); i += CHUNK) {
      result.add(documents.subList(i, Math.min(documents.size(), i + CHUNK)));
    }
    return result;
  }

  private static List<Integer> ids(List<Invoice> documents) {
    return documents.stream().map(Invoice::getId).toList();
  }

  /**
   * Issued invoices and credit notes whose document date lies in the period (the period itself is
   * filtered in SQL, inclusive), by date and then number.
   */
  private List<Invoice> documentsIn(LocalDate from, LocalDate to) {
    return invoiceRepository.findByInvoiceDateBetween(from, to).stream()
        .filter(doc -> DocumentType.isBookkeepingRecord(doc.getDocumentTypeId()))
        .filter(doc -> doc.getDocumentStatusId() != DocumentStatus.DRAFT)
        .sorted(
            Comparator.comparing(Invoice::getInvoiceDate).thenComparing(Invoice::getDocumentNumber))
        .toList();
  }

  /**
   * Adds the PDF snapshot and, if the master data suffices, the XRechnung of each document. A PDF
   * that cannot be produced breaks the export off (the ZIP stays unreadable): an archive that
   * silently lacks a document's file would look complete, and the export must never be shortened
   * without notice.
   */
  private void addDocuments(ZipOutputStream zip, List<Invoice> documents) throws IOException {
    for (Invoice doc : documents) {
      String base = "dokumente/" + doc.getDocumentNumber().replaceAll("[^A-Za-z0-9._-]", "_");
      // The same file the download hands out: the issue-time snapshot as PDF/A-3, with the
      // XRechnung attached when the data suffices.
      put(zip, base + ".pdf", pdfOf(doc));
      if (eInvoiceService.check(doc.getId()).isEmpty()) {
        put(
            zip,
            base + "_xrechnung.xml",
            eInvoiceService.xrechnung(doc.getId()).getBytes(StandardCharsets.UTF_8));
      }
    }
  }

  /** The document's PDF; a rendering failure names the document. */
  private byte[] pdfOf(Invoice doc) {
    try {
      return documentPdfService.pdf(doc);
    } catch (RuntimeException e) {
      throw e; // limits, the snapshot's timeout and database errors keep their meaning
    } catch (Exception e) {
      throw new IllegalStateException(
          "No PDF for " + doc.getDocumentNumber() + " in the GoBD export", e);
    }
  }

  private static void addItems(
      Writer out, String number, List<InvoiceItem> items, String parent, AtomicInteger counter)
      throws IOException {
    if (items == null) {
      return;
    }
    for (InvoiceItem item : items) {
      String position = String.valueOf(counter.incrementAndGet());
      boolean note = InvoiceItem.ItemType.CUSTOM.getValue().equalsIgnoreCase(item.getItemType());
      GobdCsv.row(
          out,
          number,
          position,
          parent,
          item.getItemType(),
          item.getItemName(),
          item.getItemDescription(),
          note ? "" : GobdCsv.quantity(item.getQuantity()),
          item.getUnit(),
          note ? "" : GobdCsv.decimal(item.getUnitPrice()),
          note ? "" : GobdCsv.decimal(item.getTotalPrice()),
          note ? "" : GobdCsv.decimal(item.getTaxRatePercent()));
      addItems(out, number, item.getChildren(), position, counter);
    }
  }

  private String numberOf(int invoiceId) {
    Invoice invoice = invoiceRepository.findById(invoiceId);
    return invoice == null ? "" : invoice.getDocumentNumber();
  }

  private static String statusName(int statusId) {
    return switch (statusId) {
      case DocumentStatus.SENT -> "Ausgestellt";
      case DocumentStatus.PARTIALLY_PAID -> "Teilweise bezahlt";
      case DocumentStatus.PAID -> "Bezahlt";
      case DocumentStatus.CANCELLED -> "Storniert";
      default -> String.valueOf(statusId);
    };
  }

  private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(content);
    zip.closeEntry();
  }
}
