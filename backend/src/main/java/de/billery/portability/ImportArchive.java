package de.billery.portability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.export.ExportLimitException;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A company export received for the import (#17, #76): stored in a temporary file of its own
 * (decrypted on the way when it is encrypted, never larger than the limit), its manifest read, its
 * format version and the SHA-256 of every table and file checked before a single row is used. Only
 * entries the manifest names are ever read, each with a size limit, so a crafted archive can
 * neither point outside nor inflate. {@link #close()} deletes the temporary file.
 */
final class ImportArchive implements AutoCloseable {

  /** The largest manifest, table line and uploaded file the import reads. */
  static final int MAX_MANIFEST = 4 * 1024 * 1024;

  static final int MAX_FILE = 16 * 1024 * 1024;

  static final long MAX_TABLE = 2L * 1024 * 1024 * 1024;

  /** All entries together, unpacked: a small archive cannot expand without bound while checked. */
  static final long MAX_TOTAL = 4L * 1024 * 1024 * 1024;

  /** The most uploaded files an export may list. */
  static final int MAX_FILES = 10_000;

  /** The longest table row (one JSON line) the import reads; a frozen document is far smaller. */
  static final int MAX_LINE = 16 * 1024 * 1024;

  /** Decimals stay exact even when a crafted export writes them as JSON numbers. */
  private static final ObjectMapper JSON =
      new ObjectMapper()
          .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

  private static final byte[] ZIP = {'P', 'K', 3, 4};

  private final Path temp;
  private final ZipFile zip;
  private final JsonNode manifest;

  private ImportArchive(Path temp, ZipFile zip, JsonNode manifest) {
    this.temp = temp;
    this.zip = zip;
    this.manifest = manifest;
  }

  /**
   * Receives and checks an export.
   *
   * @param body the uploaded file
   * @param password its password, null or empty when none was given
   * @param maxBytes the largest export (after decryption) accepted
   * @return the checked archive; always close it
   * @throws IOException if reading the upload fails
   */
  static ImportArchive receive(InputStream body, char[] password, long maxBytes)
      throws IOException {
    // closed when the upload is copied; the servlet container owns the body underneath
    try (BufferedInputStream in = new BufferedInputStream(body)) {
      return receiveBuffered(in, password, maxBytes);
    }
  }

  private static ImportArchive receiveBuffered(
      BufferedInputStream in, char[] password, long maxBytes) throws IOException {
    in.mark(16);
    byte[] head = in.readNBytes(8);
    in.reset();
    boolean encrypted = ExportCipher.isEncrypted(head);
    if (encrypted && (password == null || password.length == 0)) {
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_PASSWORD_REQUIRED.with());
    }
    if (!encrypted && (head.length < 4 || !java.util.Arrays.equals(head, 0, 4, ZIP, 0, 4))) {
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_NOT_AN_EXPORT.with());
    }
    Path temp = Files.createTempFile("billery-import-", ".zip");
    try {
      try (InputStream source = encrypted ? ExportCipher.decrypting(in, password) : in) {
        copyLimited(source, temp, maxBytes);
      }
      ZipFile zip = new ZipFile(temp.toFile());
      try {
        return new ImportArchive(temp, zip, checkedManifest(zip, maxBytes));
      } catch (RuntimeException | IOException e) {
        zip.close();
        throw e;
      }
    } catch (ExportCipher.WrongPasswordException e) {
      Files.deleteIfExists(temp);
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_WRONG_PASSWORD.with(), e);
    } catch (java.util.zip.ZipException e) {
      Files.deleteIfExists(temp);
      throw damaged("no readable ZIP", e);
    } catch (RuntimeException | IOException e) {
      Files.deleteIfExists(temp);
      throw e;
    }
  }

  private static void copyLimited(InputStream in, Path target, long maxBytes) throws IOException {
    long copied = 0;
    byte[] buffer = new byte[64 * 1024];
    try (OutputStream out = Files.newOutputStream(target)) {
      for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
        copied += read;
        if (copied > maxBytes) {
          throw new ExportLimitException(
              ErrorCode.COMPANY_IMPORT_TOO_LARGE.with("max", maxBytes / (1024 * 1024)));
        }
        out.write(buffer, 0, read);
      }
    }
  }

  /**
   * The manifest, after its format, version and every checksum it names were checked. The uploaded
   * files together may not exceed {@code maxFiles}: the import stores them outside database
   * control, so a small archive of well-compressing files must not leave gigabytes behind.
   */
  private static JsonNode checkedManifest(ZipFile zip, long maxFiles) throws IOException {
    ZipEntry entry = zip.getEntry("manifest.json");
    if (entry == null) {
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_NOT_AN_EXPORT.with());
    }
    JsonNode manifest;
    try (InputStream in = zip.getInputStream(entry)) {
      manifest = JSON.readTree(in.readNBytes(MAX_MANIFEST));
    }
    if (!CompanyFormat.FORMAT.equals(manifest.path("format").asText())) {
      throw new BadRequestException(ErrorCode.COMPANY_IMPORT_NOT_AN_EXPORT.with());
    }
    int version = manifest.path("formatVersion").asInt(-1);
    java.util.Set<String> allowedTables = CompanyFormat.tableNamesForVersion(version);
    if (allowedTables == null) {
      throw new BadRequestException(
          ErrorCode.COMPANY_IMPORT_UNKNOWN_VERSION.with(
              "version", version, "supported", CompanyFormat.VERSION));
    }
    if (manifest.path("tables").size() > allowedTables.size()
        || manifest.path("files").size() > MAX_FILES) {
      throw damaged("more tables or files than an export holds", null);
    }
    java.util.Set<String> seenTables = new java.util.HashSet<>();
    java.util.concurrent.atomic.AtomicLong total = new java.util.concurrent.atomic.AtomicLong();
    for (JsonNode table : manifest.path("tables")) {
      String tableName = table.path("name").asText();
      if (!allowedTables.contains(tableName) || !seenTables.add(tableName)) {
        throw damaged("unexpected table " + tableName + " for format version " + version, null);
      }
      verify(zip, table.path("file").asText(), table.path("sha256").asText(), MAX_TABLE, total);
    }
    long files = 0;
    for (JsonNode file : manifest.path("files")) {
      for (JsonNode address : file.path("addresses")) {
        // only real upload addresses: the import rewrites them in every text value
        if (!CompanyFormat.UPLOAD_ADDRESS.matcher(address.asText()).matches()) {
          throw damaged("a file names an address that is no upload", null);
        }
      }
      if (!file.path("missing").asBoolean(false)) {
        files +=
            verify(zip, file.path("file").asText(), file.path("sha256").asText(), MAX_FILE, total);
        if (files > maxFiles) {
          throw damaged("the files are larger than an import accepts", null);
        }
      }
    }
    return manifest;
  }

  /** Checks one entry's size and checksum; returns its unpacked size. */
  private static long verify(
      ZipFile zip,
      String name,
      String expected,
      long max,
      java.util.concurrent.atomic.AtomicLong total)
      throws IOException {
    ZipEntry entry = name.isEmpty() ? null : zip.getEntry(name);
    if (entry == null) {
      throw damaged(name + " is missing", null);
    }
    MessageDigest digest = sha256();
    long read = 0;
    try (InputStream in = new DigestInputStream(zip.getInputStream(entry), digest)) {
      byte[] buffer = new byte[64 * 1024];
      for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
        read += n;
        if (read > max || total.addAndGet(n) > MAX_TOTAL) {
          throw damaged(name + " is too large", null);
        }
      }
    }
    if (!HexFormat.of().formatHex(digest.digest()).equals(expected)) {
      throw damaged(name + " does not match its checksum", null);
    }
    return read;
  }

  private static BadRequestException damaged(String detail, Throwable cause) {
    return new BadRequestException(ErrorCode.COMPANY_IMPORT_DAMAGED.with("detail", detail), cause);
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
    }
  }

  /**
   * Streams the rows of a table, one at a time; a table the export lacks has none.
   *
   * @param table the table
   * @param row called with each row (column to JSON value)
   * @throws IOException if reading fails
   */
  @SuppressWarnings("unchecked")
  void eachRow(String table, Consumer<Map<String, Object>> row) throws IOException {
    for (JsonNode entry : manifest.path("tables")) {
      if (!table.equals(entry.path("name").asText())) {
        continue;
      }
      ZipEntry file = zip.getEntry(entry.path("file").asText());
      try (BufferedReader lines =
          new BufferedReader(
              new InputStreamReader(zip.getInputStream(file), StandardCharsets.UTF_8))) {
        for (String line = nextLine(lines); line != null; line = nextLine(lines)) {
          if (!line.isBlank()) {
            row.accept(JSON.readValue(line, LinkedHashMap.class));
          }
        }
      }
    }
  }

  /**
   * @return where the export came from, for the history of the imported documents: the Billery
   *     version that wrote it and when
   */
  String source() {
    return "Billery "
        + manifest.path("appVersion").asText("?")
        + ", Export vom "
        + manifest.path("createdAt").asText("?");
  }

  /** One line, at most {@link #MAX_LINE} characters (a longer one is refused, never buffered). */
  private static String nextLine(BufferedReader in) throws IOException {
    StringBuilder line = new StringBuilder();
    for (int c = in.read(); c >= 0; c = in.read()) {
      if (c == '\n') {
        return line.toString();
      }
      if (line.length() >= MAX_LINE) {
        throw damaged("a table row is longer than " + MAX_LINE / (1024 * 1024) + " MB", null);
      }
      line.append((char) c);
    }
    return line.isEmpty() ? null : line.toString();
  }

  /**
   * @return the uploaded files the manifest names: name, the addresses that named it, and whether
   *     it is missing
   */
  List<JsonNode> files() {
    return java.util.stream.StreamSupport.stream(manifest.path("files").spliterator(), false)
        .toList();
  }

  /**
   * @param file an entry of {@link #files()} that is not missing
   * @return its content
   * @throws IOException if reading fails
   */
  byte[] content(JsonNode file) throws IOException {
    ZipEntry entry = zip.getEntry(file.path("file").asText());
    try (InputStream in = zip.getInputStream(entry)) {
      return in.readNBytes(MAX_FILE);
    }
  }

  @Override
  public void close() throws IOException {
    try {
      zip.close();
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
