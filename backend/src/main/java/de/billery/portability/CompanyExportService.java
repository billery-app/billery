package de.billery.portability;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.config.AppVersion;
import de.billery.repository.CompanyDataRepository;
import de.billery.service.ExportRuns;
import de.billery.service.ZipExportRun;
import de.billery.storage.FileStorage;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Service;

/**
 * The complete export of a company (#17, #76): every table of {@link CompanyFormat#TABLES} as JSON
 * Lines, the uploaded files its data refer to (logos in templates, company data and the frozen HTML
 * of issued documents) and a manifest with the format version and the SHA-256 of every entry. One
 * consistent database state ({@link ExportRuns}: one snapshot, one export per company, the limits
 * of {@code export.*}), streamed: one row and one file at a time are in memory.
 *
 * <p>Restoring it (into an empty company of any mode) is the import, the next step of #76.
 */
@Service
public class CompanyExportService {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final CompanyDataRepository data;
  private final FileStorage storage;
  private final ExportRuns runs;
  private final AppVersion appVersion;

  /**
   * @param data reads the tables
   * @param storage reads the uploaded files
   * @param runs slots, snapshot, export lock and limits shared with the GoBD export
   * @param appVersion the version that wrote the export (in the manifest)
   */
  public CompanyExportService(
      CompanyDataRepository data, FileStorage storage, ExportRuns runs, AppVersion appVersion) {
    this.data = data;
    this.storage = storage;
    this.runs = runs;
    this.appVersion = appVersion;
  }

  /**
   * Takes an export slot and the snapshot before anything is sent (a refusal still answers 429).
   * Prepare, write and close on the same thread.
   *
   * @return the export, ready to be written; always close it
   */
  public ZipExportRun prepare() {
    return runs.start("company export");
  }

  /**
   * Writes the export of the prepared run.
   *
   * @param run from {@link #prepare()}
   * @param out where the ZIP goes
   * @throws IOException if writing fails
   */
  public void writeTo(ZipExportRun run, OutputStream out) throws IOException {
    writeTo(run, out, null);
  }

  /**
   * Writes the export, encrypted with the password when one is given ({@link ExportCipher}: the
   * last chunk is sealed only when the ZIP is complete, so a cut-off export cannot be opened).
   *
   * @param run from {@link #prepare()}
   * @param out where the export goes
   * @param password the password, null or empty for an unencrypted ZIP
   * @throws IOException if writing fails
   */
  @SuppressWarnings("PMD.UseVarargs") // a password, not a list of arguments
  public void writeTo(ZipExportRun run, OutputStream out, char[] password) throws IOException {
    if (password == null || password.length == 0) {
      run.writeTo(out, this::write);
      return;
    }
    ExportCipher.Sealing sealed = ExportCipher.encrypting(out, password);
    run.writeTo(sealed, this::write);
    sealed.finish();
  }

  private void write(ZipOutputStream zip) throws IOException {
    Set<String> uploads = new LinkedHashSet<>();
    List<Map<String, Object>> tables = new ArrayList<>();
    for (CompanyFormat.Table table : CompanyFormat.TABLES) {
      tables.add(writeTable(zip, table, uploads));
    }
    List<Map<String, Object>> files = writeFiles(zip, uploads);
    Map<String, Object> manifest = new LinkedHashMap<>();
    manifest.put("format", CompanyFormat.FORMAT);
    manifest.put("formatVersion", CompanyFormat.VERSION);
    manifest.put("appVersion", appVersion.version());
    manifest.put("createdAt", Instant.now().toString());
    manifest.put("tables", tables);
    manifest.put("files", files);
    zip.putNextEntry(new ZipEntry("manifest.json"));
    zip.write(JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
    zip.closeEntry();
  }

  private Map<String, Object> writeTable(
      ZipOutputStream zip, CompanyFormat.Table table, Set<String> uploads) throws IOException {
    String name = "tables/" + table.name() + ".jsonl";
    zip.putNextEntry(new ZipEntry(name));
    MessageDigest digest = sha256();
    OutputStream out = new DigestOutputStream(new NonClosing(zip), digest);
    int[] rows = {0};
    try {
      data.eachRow(
          table,
          row -> {
            Map<String, Object> values = RowJson.read(row, uploads::add);
            if ("user_settings".equals(table.name())
                && !CompanyFormat.isCompanySetting(String.valueOf(values.get("setting_key")))) {
              return;
            }
            try {
              out.write(JSON.writeValueAsBytes(values));
              out.write('\n');
            } catch (IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
            rows[0]++;
          });
    } catch (java.io.UncheckedIOException e) {
      throw new IOException("writing " + name + " failed", e);
    }
    zip.closeEntry();
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("name", table.name());
    entry.put("file", name);
    entry.put("rows", rows[0]);
    entry.put("sha256", HexFormat.of().formatHex(digest.digest()));
    return entry;
  }

  /**
   * Adds every uploaded file the data refer to, once per file name, with the addresses that named
   * it (the import rewrites them to its own storage). A file the storage no longer has is listed as
   * missing instead of breaking the export off: the documents stay complete without it.
   */
  private List<Map<String, Object>> writeFiles(ZipOutputStream zip, Set<String> addresses)
      throws IOException {
    Map<String, List<String>> byName = new LinkedHashMap<>();
    for (String address : addresses) {
      Matcher matcher = CompanyFormat.UPLOAD_ADDRESS.matcher(address);
      if (matcher.matches()) {
        byName.computeIfAbsent(matcher.group(1), k -> new ArrayList<>()).add(address);
      }
    }
    List<Map<String, Object>> files = new ArrayList<>();
    for (Map.Entry<String, List<String>> file : byName.entrySet()) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("name", file.getKey());
      entry.put("addresses", file.getValue());
      Optional<byte[]> content = read(file.getValue());
      if (content.isEmpty()) {
        entry.put("missing", true);
      } else {
        zip.putNextEntry(new ZipEntry("files/" + file.getKey()));
        zip.write(content.get());
        zip.closeEntry();
        entry.put("file", "files/" + file.getKey());
        entry.put("sha256", HexFormat.of().formatHex(sha256().digest(content.get())));
      }
      files.add(entry);
    }
    return files;
  }

  /** The file behind the first address the storage can read. */
  private Optional<byte[]> read(List<String> addresses) throws IOException {
    for (String address : addresses) {
      Optional<byte[]> content = storage.read(address);
      if (content.isPresent()) {
        return content;
      }
    }
    return Optional.empty();
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
    }
  }

  /** Lets an entry be written through a stream chain without closing the ZIP. */
  private static final class NonClosing extends java.io.FilterOutputStream {
    NonClosing(OutputStream out) {
      super(out);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      out.write(b, off, len);
    }

    @Override
    public void close() {
      // the ZIP entry is closed by the caller
    }
  }
}
