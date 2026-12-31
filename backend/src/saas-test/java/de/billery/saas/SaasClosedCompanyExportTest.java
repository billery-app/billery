package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.portability.ExportCipher;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The password-protected company export in a closed or suspended company: the owner may still
 * download it with a password and it is recorded in the administration log, while every other role
 * is refused and every other write, the company import included, stays read-only.
 */
class SaasClosedCompanyExportTest extends SaasApiTestBase {

  /** A throw-away password, created per run. */
  private static final String PASSWORD = UUID.randomUUID().toString();

  @Test
  void theOwnerExportsWithAPasswordInAClosedOrSuspendedCompany() throws Exception {
    String owner = token(idpA, "closed-export", "closed-export@example.org");
    int tenant = signUp(owner, "Closed Export");
    List<String> others = List.of("ADMIN", "BOOKKEEPER", "ACCOUNTANT", "READER");
    for (String role : others) {
      String name = "closed-export-" + role.toLowerCase(java.util.Locale.ROOT);
      member(userId(token(idpA, name, name + "@example.org")), tenant, role);
    }
    String body = "{\"password\":\"" + PASSWORD + "\"}";
    assertDecryptable(export(owner, tenant, body), "ACTIVE");

    for (String status : List.of("CLOSED", "SUSPENDED")) {
      admin("UPDATE tenant SET status = '" + status + "' WHERE id = " + tenant);
      int logged = exported(tenant);
      HttpResponse<byte[]> download = export(owner, tenant, body);
      assertEquals(200, download.statusCode(), status + ": " + text(download));
      assertDecryptable(download, status);
      assertEquals(logged + 1, exported(tenant), status + ": recorded in the administration log");

      for (String role : others) {
        String name = "closed-export-" + role.toLowerCase(java.util.Locale.ROOT);
        HttpResponse<byte[]> refused =
            export(token(idpA, name, name + "@example.org"), tenant, body);
        assertEquals(403, refused.statusCode(), status + " " + role + ": " + text(refused));
      }
      Reply imported = post("/api/company/import", owner, tenant, "{}");
      assertEquals(403, imported.status(), status + ": " + imported.body());
      assertEquals("saas.tenantReadOnly", imported.json().get("code").asText(), status);
      Reply customer = post("/api/customers", owner, tenant, "{\"firstName\":\"A\"}");
      assertEquals(403, customer.status(), status + ": " + customer.body());
      assertEquals("saas.tenantReadOnly", customer.json().get("code").asText(), status);
    }
  }

  private static void assertDecryptable(HttpResponse<byte[]> download, String status)
      throws Exception {
    assertEquals(200, download.statusCode(), status + ": " + text(download));
    assertTrue(ExportCipher.isEncrypted(download.body()), status + ": encrypted");
    byte[] zip =
        ExportCipher.decrypting(new ByteArrayInputStream(download.body()), PASSWORD.toCharArray())
            .readAllBytes();
    assertTrue(zip.length > 4 && zip[0] == 'P' && zip[1] == 'K', status + ": a ZIP inside");
  }

  private HttpResponse<byte[]> export(String token, int tenant, String body) throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(origin + "/api/company/export"))
            .timeout(Duration.ofSeconds(60))
            .header("Origin", origin)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", Integer.toString(tenant))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
  }

  private static String text(HttpResponse<byte[]> response) {
    return new String(response.body(), StandardCharsets.UTF_8);
  }

  /** How many completed company exports the tenant's administration log holds. */
  private static int exported(int tenant) throws SQLException {
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "SELECT count(*) FROM tenant_audit WHERE tenant_id = "
                    + tenant
                    + " AND action = 'COMPANY_EXPORTED' AND details = 'vollständig'")) {
      rs.next();
      return rs.getInt(1);
    }
  }
}
