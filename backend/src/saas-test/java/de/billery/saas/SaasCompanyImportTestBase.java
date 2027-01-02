package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Helpers of the SaaS company import tests (#172), over HTTP against PostgreSQL: a filled source
 * company, its export (plain or encrypted), the import with its optional headers, and what the
 * database and the upload directory hold afterwards.
 */
abstract class SaasCompanyImportTestBase extends SaasApiTestBase {

  /** Optional headers of {@code POST /api/company/import}. */
  record Extra(String password, String source, String terms, String dpa) {
    static final Extra NONE = new Extra(null, null, null, null);
  }

  /** {@code POST /api/tenants}, from {@code source} when not null (X-Forwarded-For). */
  Reply signUp(String token, String json, String source) throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(origin + "/api/tenants"))
            .timeout(Duration.ofSeconds(20))
            .header("Origin", origin)
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.ofString(json));
    if (source != null) {
      request.header("X-Forwarded-For", source);
    }
    HttpResponse<String> response =
        HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    return new Reply(response.statusCode(), response.body());
  }

  int created(String token, String name, String source) throws Exception {
    Reply reply = signUp(token, "{\"name\":\"" + name + "\"}", source);
    assertEquals(201, reply.status(), reply.body());
    return reply.json().get("tenantId").asInt();
  }

  /**
   * Fills a company: owner with the logo, a customer and a draft offer.
   *
   * @return the logo's signed address
   */
  String fill(String token, int tenant, String companyName, byte[] logo) throws Exception {
    Reply uploaded = upload(token, tenant, logo);
    assertEquals(200, uploaded.status(), uploaded.body());
    String url = uploaded.json().get("url").asText();
    Reply owner =
        post(
            "/api/owners",
            token,
            tenant,
            "{\"firstName\":\"Nora\",\"lastName\":\"Name\",\"companyName\":\""
                + companyName
                + "\",\"logoUrl\":\""
                + url
                + "\"}");
    assertEquals(200, owner.status(), owner.body());
    Reply customer =
        post(
            "/api/customers",
            token,
            tenant,
            "{\"firstName\":\"Kai\",\"lastName\":\"Importkunde\",\"postalCode\":\"1\","
                + "\"city\":\"O\",\"street\":\"S\",\"houseNumber\":1}");
    assertEquals(200, customer.status(), customer.body());
    Reply offer =
        post(
            "/api/invoices",
            token,
            tenant,
            "{\"customerId\":"
                + customer.json().get("id").asInt()
                + ",\"invoiceDate\":\"2026-03-01\",\"dueDate\":\"2026-03-15\","
                + "\"workStartDate\":\"2026-03-01\",\"taxRate\":19,\"documentTypeId\":2,"
                + "\"items\":[{\"itemType\":\"service\",\"itemName\":\"Beratung\","
                + "\"unit\":\"Std\",\"quantity\":1,\"unitPrice\":100,\"taxRatePercent\":19}]}");
    assertEquals(2, offer.status() / 100, offer.body());
    return url;
  }

  /** {@code GET /api/company/export}, or encrypted {@code POST} with a JSON body. */
  byte[] export(String token, int tenant, String password) throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(origin + "/api/company/export"))
            .timeout(Duration.ofSeconds(60))
            .header("Origin", origin)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", Integer.toString(tenant));
    if (password == null) {
      request.GET();
    } else {
      request
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"" + password + "\"}"));
    }
    HttpResponse<byte[]> response =
        HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, response.statusCode(), new String(response.body(), StandardCharsets.UTF_8));
    return response.body();
  }

  /** {@code POST /api/company/import} with the export as an octet stream. */
  Reply importInto(String token, int tenant, byte[] export, Extra extra) throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(origin + "/api/company/import"))
            .timeout(Duration.ofSeconds(60))
            .header("Origin", origin)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", Integer.toString(tenant))
            .header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofByteArray(export));
    if (extra.password() != null) {
      byte[] utf8 = extra.password().getBytes(StandardCharsets.UTF_8);
      request.header("X-Billery-Password", java.util.Base64.getEncoder().encodeToString(utf8));
    }
    if (extra.source() != null) {
      request.header("X-Forwarded-For", extra.source());
    }
    if (extra.terms() != null) {
      request.header("X-Billery-Terms-Version", extra.terms());
    }
    if (extra.dpa() != null) {
      request.header("X-Billery-Dpa-Version", extra.dpa());
    }
    HttpResponse<String> response =
        HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    return new Reply(response.statusCode(), response.body());
  }

  /** A path of the server or an absolute URL, never prefixed twice. */
  String url(String path) {
    return path.startsWith("http") ? path : "http://localhost:" + port + path;
  }

  /** The tenant id of a successful import's report, 0 when the report names none. */
  static int tenantOf(Reply imported) throws Exception {
    return imported.json().path("tenantId").asInt(0);
  }

  /** The {@code tenant} rows. */
  static int tenants() throws SQLException {
    return Integer.parseInt(rows("SELECT count(*) FROM tenant").get(0));
  }

  static String tenantName(int tenant) throws SQLException {
    return rows("SELECT name FROM tenant WHERE id = " + tenant).get(0);
  }

  /** The {@code signup} counts of {@code daily_quota}, summed per scope. */
  static Map<String, String> signUps() throws SQLException {
    Map<String, String> counts = new TreeMap<>();
    for (String row :
        rows(
            "SELECT scope || '=' || sum(used) FROM daily_quota WHERE quota = 'signup'"
                + " GROUP BY scope")) {
      String[] parts = row.split("=", 2);
      counts.put(parts[0], parts[1]);
    }
    return counts;
  }

  /** Every action of a tenant's administration log, oldest first. */
  static List<String> audit(int tenant) throws SQLException {
    return rows("SELECT action FROM tenant_audit WHERE tenant_id = " + tenant + " ORDER BY id");
  }

  /** The history actions of a tenant's documents. */
  static List<String> history(int tenant) throws SQLException {
    return rows("SELECT action FROM document_history WHERE tenant_id = " + tenant + " ORDER BY id");
  }

  static List<String> rows(String query) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs = statement.executeQuery(query)) {
      while (rs.next()) {
        rows.add(rs.getString(1));
      }
    }
    return rows;
  }

  /** The files in the upload directory, as {@code <tenant>/<name>}. */
  static Set<String> storedFiles() throws Exception {
    Set<String> files = new TreeSet<>();
    try (Stream<Path> walk = Files.walk(uploads)) {
      walk.filter(Files::isRegularFile)
          .forEach(file -> files.add(uploads.relativize(file).toString().replace('\\', '/')));
    }
    return files;
  }

  /** The stored file of a signed upload address {@code /uploads/<tenant>/<name>?sig=…}. */
  static String storedPath(String url) {
    String path = URI.create(url).getPath();
    return Path.of(path.substring("/uploads/".length())).toString().replace('\\', '/');
  }

  /**
   * Sets one column in every row of a table file ({@code tables/<table>.jsonl}).
   *
   * @param value a string or a number
   */
  static String withColumn(String rows, String column, Object value) {
    StringBuilder out = new StringBuilder();
    for (String line : rows.split("\n")) {
      if (!line.isBlank()) {
        out.append(withField(line, column, value)).append('\n');
      }
    }
    return out.toString();
  }

  /** A JSON object with one field set. */
  static String withField(String json, String field, Object value) {
    try {
      ObjectNode node = (ObjectNode) JSON.readTree(json);
      node.set(field, JSON.valueToTree(value));
      return JSON.writeValueAsString(node);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  /**
   * Rewrites one entry of an export ZIP.
   *
   * @param keepChecksum leaves the manifest's SHA-256 as it was (a damaged export)
   */
  static byte[] rewrite(
      byte[] zip, String entry, UnaryOperator<String> change, boolean keepChecksum)
      throws Exception {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
        entries.put(e.getName(), in.readAllBytes());
      }
    }
    String changed = change.apply(new String(entries.get(entry), StandardCharsets.UTF_8));
    byte[] after = changed.getBytes(StandardCharsets.UTF_8);
    entries.put(entry, after);
    if (!keepChecksum && !"manifest.json".equals(entry)) {
      ObjectNode manifest = (ObjectNode) JSON.readTree(entries.get("manifest.json"));
      String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(after));
      long lines = changed.lines().filter(line -> !line.isBlank()).count();
      manifest
          .get("tables")
          .forEach(
              table -> {
                if (entry.equals(table.path("file").asText())) {
                  ((ObjectNode) table).put("sha256", sha).put("rows", lines);
                }
              });
      entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zipOut = new ZipOutputStream(out)) {
      for (Map.Entry<String, byte[]> e : entries.entrySet()) {
        zipOut.putNextEntry(new ZipEntry(e.getKey()));
        zipOut.write(e.getValue());
        zipOut.closeEntry();
      }
    }
    return out.toByteArray();
  }
}
