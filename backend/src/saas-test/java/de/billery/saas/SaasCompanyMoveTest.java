package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

/**
 * Moving a company inside the SaaS (#76), over HTTP against PostgreSQL: the owner exports company A
 * and imports it into a new, empty company B. B then holds A's data with logo addresses of its own
 * (signed for B); A is unchanged. A second import while B holds data creates a new company C (#172)
 * with logo addresses of its own; B stays as it was.
 */
class SaasCompanyMoveTest extends SaasApiTestBase {

  @Test
  void anOwnerMovesACompanyIntoANewOne() throws Exception {
    String owner = token(idpA, "move-owner", "move@example.com");
    int a = created(owner, "Umzug Alt GmbH");
    String logo = upload(owner, a, PNG).json().get("url").asText();
    assertEquals(
        200,
        call(
                "POST",
                "/api/owners",
                owner,
                a,
                "{\"firstName\":\"Mia\",\"lastName\":\"Umzug\",\"companyName\":\"Umzug Alt GmbH\","
                    + "\"logoUrl\":\""
                    + logo
                    + "\"}")
            .status());
    assertEquals(
        200,
        call(
                "POST",
                "/api/customers",
                owner,
                a,
                "{\"firstName\":\"Kunde\",\"lastName\":\"Umzugstest\",\"postalCode\":\"1\","
                    + "\"city\":\"O\",\"street\":\"W\",\"houseNumber\":1}")
            .status());

    HttpResponse<byte[]> export = request("GET", "/api/company/export", owner, a, null);
    assertEquals(200, export.statusCode());

    int b = created(owner, "Umzug Neu GmbH");
    HttpResponse<byte[]> imported = request("POST", "/api/company/import", owner, b, export.body());
    assertEquals(200, imported.statusCode(), new String(imported.body()));

    assertTrue(get("/api/customers/page?page=0&size=20", owner, b).body().contains("Umzugstest"));
    String moved = get("/api/owners/primary", owner, b).json().get("logoUrl").asText();
    assertTrue(moved.startsWith("/uploads/" + b + "/"), moved);
    assertArrayEquals(PNG, fetch(url(moved)).body(), "B's own copy");
    assertEquals(logo, get("/api/owners/primary", owner, a).json().get("logoUrl").asText());

    HttpResponse<byte[]> again = request("POST", "/api/company/import", owner, b, export.body());
    assertEquals(200, again.statusCode(), "#172: a new company, " + new String(again.body()));
    int c = JSON.readTree(again.body()).path("tenantId").asInt(0);
    assertTrue(c > 0 && c != a && c != b, "the report names the new company: " + c);
    String inC = get("/api/owners/primary", owner, c).json().get("logoUrl").asText();
    assertTrue(inC.startsWith("/uploads/" + c + "/"), inC);
    assertArrayEquals(PNG, fetch(url(inC)).body(), "C's own copy");
    assertEquals(moved, get("/api/owners/primary", owner, b).json().get("logoUrl").asText());
    assertArrayEquals(PNG, fetch(url(moved)).body(), "B's copy is still there");
  }

  /** A path of the server or an absolute URL, never prefixed twice. */
  private String url(String path) {
    return path.startsWith("http") ? path : "http://localhost:" + port + path;
  }

  private int created(String token, String name) throws Exception {
    Reply reply = call("POST", "/api/tenants", token, null, "{\"name\":\"" + name + "\"}");
    assertEquals(201, reply.status(), reply.body());
    return reply.json().get("tenantId").asInt();
  }

  private HttpResponse<byte[]> request(
      String method, String path, String token, int tenant, byte[] body) throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(origin + path))
            .header("Origin", origin)
            .header("Authorization", "Bearer " + token)
            .header("X-Tenant-Id", Integer.toString(tenant))
            .header("Content-Type", "application/octet-stream");
    request.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofByteArray(body));
    return java.net.http.HttpClient.newHttpClient()
        .send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
  }
}
