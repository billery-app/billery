package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Share links for the tax adviser in SaaS (#73): the token alone decides the company, a link
 * exports only its own company's data (also when a signed-in user of another company sends it), and
 * links of another company can neither be listed nor revoked. The general guard of {@code
 * SaasIsolationTest} points here for the link endpoints.
 */
class SaasDatevLinkTest extends SaasApiTestBase {

  private static final String ADVISER =
      "{\"from\":\"2026-01-01\",\"to\":\"2026-12-31\",\"settings\":{\"consultantNumber\":29098,"
          + "\"clientNumber\":55003,\"fiscalYearStartMonth\":1,\"accountLength\":4,"
          + "\"chartOfAccounts\":\"SKR03\"}}";

  private String alice;
  private String bob;
  private int tenantA;
  private int tenantB;

  @BeforeEach
  void companies() throws Exception {
    String run = Long.toString(System.nanoTime(), 36);
    alice = token(idpA, "link-alice-" + run, "link-alice-" + run + "@example.com");
    bob = token(idpA, "link-bob-" + run, "link-bob-" + run + "@example.com");
    tenantA = signUp(alice, "Link A " + run);
    tenantB = signUp(bob, "Link B " + run);
    company(alice, tenantA, "Alfaro");
    company(bob, tenantB, "Bergmann");
  }

  @Test
  void aLinkExportsOnlyItsOwnCompany() throws Exception {
    String token = link(alice, tenantA);

    String master = masterData(export(token, null, null));

    assertTrue(master.contains("Alfaro"), master);
    assertFalse(master.contains("Bergmann"), "another company's customer: " + master);
  }

  @Test
  void aSignedInUserOfAnotherCompanyStillGetsOnlyTheLinksCompany() throws Exception {
    String token = link(alice, tenantA);

    String master = masterData(export(token, bob, tenantB));

    assertTrue(master.contains("Alfaro"), master);
    assertFalse(master.contains("Bergmann"), master);
  }

  @Test
  void linksOfAnotherCompanyCanNeitherBeListedNorRevoked() throws Exception {
    String bobsToken = link(bob, tenantB);
    int bobsLink = get("/api/settings/datev/links", bob, tenantB).json().get(0).get("id").asInt();

    assertEquals(0, get("/api/settings/datev/links", alice, tenantA).json().size());
    assertEquals(
        204,
        call("DELETE", "/api/settings/datev/links/" + bobsLink, alice, tenantA, null).status());

    assertEquals(200, info(bobsToken).statusCode(), "Bob's link still works");
    assertEquals(1, get("/api/settings/datev/links", bob, tenantB).json().size());
  }

  @Test
  void revokedUnknownAndMissingTokensAreRefused() throws Exception {
    String token = link(alice, tenantA);
    int id = get("/api/settings/datev/links", alice, tenantA).json().get(0).get("id").asInt();
    assertEquals(200, info(token).statusCode());

    assertEquals(
        204, call("DELETE", "/api/settings/datev/links/" + id, alice, tenantA, null).status());

    assertEquals(404, info(token).statusCode());
    assertEquals(404, info("x".repeat(43)).statusCode());
    assertEquals(400, info(null).statusCode());
  }

  /** Owner, a customer named {@code name} and one issued invoice of 2026. */
  private void company(String token, int tenant, String name) throws Exception {
    assertEquals(
        2,
        post(
                    "/api/owners",
                    token,
                    tenant,
                    "{\"firstName\":\"O\",\"lastName\":\""
                        + name
                        + "\",\"companyName\":\"Firma "
                        + name
                        + "\",\"postalCode\":\"10115\",\"city\":\"Berlin\",\"street\":\"Weg\","
                        + "\"houseNumber\":1,\"email\":\"o@x.de\",\"taxId\":\"DE123456789\","
                        + "\"iban\":\"DE02120300000000202051\",\"isSmallBusiness\":false}")
                .status()
            / 100);
    int customer =
        post(
                "/api/customers",
                token,
                tenant,
                "{\"firstName\":\"K\",\"lastName\":\""
                    + name
                    + "\",\"postalCode\":\"10115\",\"city\":\"Berlin\",\"street\":\"Str\","
                    + "\"houseNumber\":2,\"email\":\"c@x.de\"}")
            .json()
            .get("id")
            .asInt();
    int invoice =
        post(
                "/api/invoices",
                token,
                tenant,
                "{\"customerId\":"
                    + customer
                    + ",\"invoiceDate\":\"2026-03-01\",\"dueDate\":\"2026-03-31\","
                    + "\"workStartDate\":\"2026-03-01\",\"documentTypeId\":1,\"items\":[{"
                    + "\"itemType\":\"SERVICE\",\"itemName\":\"Beratung\",\"unit\":\"Std\","
                    + "\"quantity\":1,\"unitPrice\":100,\"taxRate\":19}]}")
            .json()
            .get("id")
            .asInt();
    Reply issued =
        call(
            "PATCH",
            "/api/invoices/" + invoice + "/status",
            token,
            tenant,
            "{\"documentStatusId\":2}");
    assertEquals(200, issued.status(), issued.body());
  }

  private String link(String token, int tenant) throws Exception {
    Reply created = post("/api/settings/datev/links", token, tenant, "{}");
    assertEquals(200, created.status(), created.body());
    return created.json().get("token").asText();
  }

  private HttpResponse<byte[]> info(String token) throws Exception {
    return raw("GET", "/api/datev-link", token, null, null, null);
  }

  private byte[] export(String token, String bearer, Integer tenant) throws Exception {
    HttpResponse<byte[]> reply =
        raw("POST", "/api/datev-link/export", token, bearer, tenant, ADVISER);
    assertEquals(200, reply.statusCode(), new String(reply.body(), Charset.defaultCharset()));
    return reply.body();
  }

  private HttpResponse<byte[]> raw(
      String method, String path, String linkToken, String bearer, Integer tenant, String body)
      throws Exception {
    String origin = "http://localhost:" + port;
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(origin + path))
            .timeout(Duration.ofSeconds(20))
            .header("Origin", origin)
            .header("Content-Type", "application/json");
    if (linkToken != null) {
      request.header("X-Datev-Link", linkToken);
    }
    if (bearer != null) {
      request.header("Authorization", "Bearer " + bearer);
    }
    if (tenant != null) {
      request.header("X-Tenant-Id", tenant.toString());
    }
    request.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
  }

  /** The master data file of an export ZIP, as DATEV reads it. */
  private static String masterData(byte[] zip) throws Exception {
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        if (entry.getName().startsWith("EXTF_Debitoren_Kreditoren_")) {
          return new String(in.readAllBytes(), Charset.forName("windows-1252"));
        }
      }
    }
    throw new AssertionError("no master data in the ZIP");
  }
}
