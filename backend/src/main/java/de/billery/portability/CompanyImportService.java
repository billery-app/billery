package de.billery.portability;

import com.fasterxml.jackson.databind.JsonNode;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.document.DocumentStateException;
import de.billery.repository.CompanyImportRepository;
import de.billery.repository.DocumentHistoryRepository;
import de.billery.repository.UserSettingsRepository;
import de.billery.storage.FileStorage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Takes a company export over into an empty company (#17, #76), in any mode: checked first ({@link
 * ImportArchive}), then written in one transaction, all or nothing. Every row gets a new id and
 * every reference is rewritten ({@link CompanyFormat#REFERENCES}); a reference to a later row is
 * set once that row exists ({@link ImportIds}). Issued documents keep their number, frozen HTML and
 * party snapshot; only the addresses of uploaded files inside them are rewritten to this
 * installation's storage. The number series come along, so no number is ever given twice.
 *
 * <p>The checksums of the export protect against damage, not against an export someone wrote by
 * hand: no installation can prove what another one did. So every imported document gets an {@code
 * IMPORTED} entry in its history, and the administration log records the import (SaaS): what came
 * from elsewhere stays recognisable, in the application and in the GoBD export.
 */
@Service
public class CompanyImportService {

  private final CompanyImportRepository rows;
  private final UserSettingsRepository settings;
  private final DocumentHistoryRepository history;
  private final FileStorage storage;
  private final TransactionTemplate transactions;
  private final long maxBytes;
  private ImportDestination destination = new ImportDestination() {};

  /** SaaS supplies provisioning. Standalone imports keep the single-company policy. */
  @Autowired(required = false)
  void setDestination(ImportDestination destination) {
    this.destination = destination;
  }

  /**
   * @param rows writes the tables
   * @param settings the company settings and the numbering lock
   * @param history marks every imported document as imported
   * @param storage where the uploaded files go
   * @param transactions one transaction for the whole import
   * @param maxBytes the largest export accepted ({@code company-import.max-bytes})
   */
  public CompanyImportService(
      CompanyImportRepository rows,
      UserSettingsRepository settings,
      DocumentHistoryRepository history,
      FileStorage storage,
      TransactionTemplate transactions,
      @Value("${company-import.max-bytes:209715200}") long maxBytes) {
    this.rows = rows;
    this.settings = settings;
    this.history = history;
    this.storage = storage;
    this.transactions = transactions;
    this.maxBytes = maxBytes;
  }

  /**
   * What an import did.
   *
   * @param rows rows written per table
   * @param missingFiles files the export named but did not contain
   * @param tenantId the company to open after the import
   * @param skippedColumns columns of the export this installation does not have
   */
  public record Report(
      Map<String, Integer> rows, int missingFiles, List<String> skippedColumns, int tenantId) {}

  /**
   * Imports an export.
   *
   * @param body the uploaded export (encrypted or not)
   * @param password its password, null when none was given
   * @return what was imported
   * @throws IOException if reading the upload fails
   * @throws DocumentStateException (409) when a single-company installation already holds data
   */
  @SuppressWarnings("PMD.UseVarargs") // a password, not a list of arguments
  public Report importCompany(InputStream body, char[] password) throws IOException {
    return importCompany(
        body, password, new ImportDestination.Signup(null, null, null), report -> {});
  }

  /** Validates before provisioning. Audit and provisioning share the row transaction. */
  public Report importCompany(
      InputStream body, char[] password, ImportDestination.Signup signup, Consumer<Report> audit)
      throws IOException {
    try (ImportArchive archive = ImportArchive.receive(body, password, maxBytes)) {
      int original = destination.currentCompany();
      String name = destination.requiresNewCompany(rows.isEmpty()) ? companyName(archive) : null;
      List<String> stored = new java.util.ArrayList<>();
      try {
        return transactions.execute(
            status -> {
              int target = name == null ? original : destination.createCompany(name, signup);
              try {
                Map<String, String> addresses =
                    new TreeMap<>(
                        Comparator.comparing(String::length)
                            .reversed()
                            .thenComparing(Comparator.naturalOrder()));
                int missing = storeFiles(archive, addresses, stored);
                Report report = write(archive, addresses, missing, target, target != original);
                audit.accept(report);
                return report;
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            });
      } catch (RuntimeException e) {
        discard(stored, e);
        throw e;
      } finally {
        destination.restoreCompany(original);
      }
    } catch (UncheckedIOException e) {
      throw new IOException(e.getCause().getMessage(), e);
    }
  }

  /** Use the first exported owner, including older exports without a company name. */
  private static String companyName(ImportArchive archive) throws IOException {
    String[] name = {null};
    archive.eachRow(
        "owner",
        row -> {
          if (name[0] == null) {
            String company = Objects.toString(row.get("company_name"), "").strip();
            String person =
                Objects.toString(row.get("first_name"), "").strip()
                    + " "
                    + Objects.toString(row.get("last_name"), "").strip();
            name[0] = company.isBlank() ? person.strip() : company;
          }
        });
    return name[0] == null || name[0].isBlank() ? "Importierte Firma" : boundedName(name[0]);
  }

  /** Both columns accept 255 characters, which PostgreSQL counts as code points. */
  private static String boundedName(String name) {
    return name.codePointCount(0, name.length()) <= 255
        ? name
        : name.substring(0, name.offsetByCodePoints(0, 255)).stripTrailing();
  }

  private void requireEmpty() {
    if (!rows.isEmpty()) {
      throw new DocumentStateException(ErrorCode.COMPANY_IMPORT_NOT_EMPTY.with());
    }
  }

  /**
   * Stores every contained file and maps each address that named it to its new address. The
   * addresses of a file the export marked missing map to nothing: they named the old installation
   * (in SaaS a signed URL of the old tenant), so no imported value keeps pointing there.
   */
  private int storeFiles(ImportArchive archive, Map<String, String> addresses, List<String> stored)
      throws IOException {
    int missing = 0;
    for (JsonNode file : archive.files()) {
      if (file.path("missing").asBoolean(false)) {
        missing++;
        for (JsonNode address : file.path("addresses")) {
          addresses.put(address.asText(), "");
        }
        continue;
      }
      String saved = storage.save(archive.content(file), extensionOf(file.path("name").asText()));
      stored.add(saved);
      for (JsonNode address : file.path("addresses")) {
        addresses.put(address.asText(), saved);
      }
    }
    return missing;
  }

  /**
   * Deletes the files of an import that failed: the rows were rolled back, so nothing names them,
   * and they may hold personal data. A file that cannot be deleted is noted on the failure.
   */
  private void discard(List<String> stored, Exception failure) {
    for (String file : stored) {
      try {
        storage.delete(file);
      } catch (IOException | RuntimeException e) {
        failure.addSuppressed(e);
      }
    }
  }

  private Report write(
      ImportArchive archive,
      Map<String, String> addresses,
      int missing,
      int tenantId,
      boolean created)
      throws IOException {
    settings.lockNumbering(); // one import (or numbering) at a time
    requireEmpty(); // again, under the lock
    rows.removeStarterData();
    ImportIds ids = new ImportIds();
    Map<String, Integer> counts = new LinkedHashMap<>();
    java.util.SortedSet<String> skipped = new TreeSet<>();
    for (CompanyFormat.Table table : CompanyFormat.TABLES) {
      int[] count = {0};
      if ("user_settings".equals(table.name())) {
        archive.eachRow(
            table.name(),
            row -> {
              String key = String.valueOf(row.get("setting_key"));
              if (CompanyFormat.isCompanySetting(key)) {
                Object value = row.get("setting_value");
                settings.updateSetting(
                    key, value == null ? null : rewrite(value.toString(), addresses));
                count[0]++;
              }
            });
      } else {
        Map<String, Integer> columns = rows.columns(table);
        archive.eachRow(
            table.name(),
            row -> {
              Map<String, Object> values = ids.prepare(table.name(), row, columns, skipped);
              values.replaceAll(
                  (column, value) ->
                      value instanceof String text ? rewrite(text, addresses) : value);
              if (created
                  && "owner".equals(table.name())
                  && values.get("company_name") instanceof String company) {
                values.put("company_name", boundedName(company));
              }
              int id = rows.insert(table, values);
              ids.inserted(table.name(), row.get("id"), id);
              count[0]++;
            });
      }
      counts.put(table.name(), count[0]);
    }
    ids.resolveLater(
        rows::setReference,
        detail -> new BadRequestException(ErrorCode.COMPANY_IMPORT_DAMAGED.with("detail", detail)));
    // Provenance, not proof: another installation made these documents. The entry (by the
    // importing user, now) says so in each document's history and in the GoBD export.
    String note = "Aus einem Firmen-Export übernommen (" + archive.source() + ")";
    for (int document : ids.newIds("invoice")) {
      history.log(document, DocumentHistoryRepository.ACTION_IMPORTED, note);
    }
    return new Report(counts, missing, List.copyOf(skipped), tenantId);
  }

  /**
   * The extension of an exported file name, when it is a plain one ({@code png}); anything else (a
   * path a hand-written export put there) stores the file as {@code bin}.
   */
  static String extensionOf(String name) {
    String extension = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
    return extension.matches("[A-Za-z0-9]{1,10}")
        ? extension.toLowerCase(java.util.Locale.ROOT)
        : "bin";
  }

  /** Replaces every address of an imported file (longest first) with its new address. */
  private static String rewrite(String text, Map<String, String> addresses) {
    if (addresses.isEmpty() || !text.contains("/uploads/")) {
      return text;
    }
    String result = text;
    for (Map.Entry<String, String> address : addresses.entrySet()) {
      result = result.replace(address.getKey(), address.getValue());
    }
    return result;
  }
}
