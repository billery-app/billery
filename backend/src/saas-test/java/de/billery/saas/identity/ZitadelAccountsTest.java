package de.billery.saas.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The calls to ZITADEL's user service v2 for an invited address, against a local stand-in that
 * records each request and answers from a table (field names checked against {@code
 * @zitadel/proto}).
 */
class ZitadelAccountsTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  /** One request the stand-in received. */
  private record Call(String path, String authorization, JsonNode body) {}

  private final List<Call> calls = new ArrayList<>();
  private final Map<String, String> answers = new HashMap<>();
  private final Map<String, Integer> statuses = new HashMap<>();
  private HttpServer zitadel;
  private ZitadelAccounts accounts;

  @BeforeEach
  void start() throws IOException {
    zitadel = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    zitadel.createContext(
        "/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          calls.add(
              new Call(
                  path,
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  JSON.readTree(exchange.getRequestBody())));
          String key =
              path.matches("/v2/users/[^/]+/invite_code") ? "/v2/users/<id>/invite_code" : path;
          byte[] body = answers.getOrDefault(key, "{}").getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(statuses.getOrDefault(key, 200), body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    zitadel.start();
    accounts =
        new ZitadelAccounts(
            "http://127.0.0.1:" + zitadel.getAddress().getPort() + "/",
            "pat-secret",
            "org-1",
            HttpClient.newHttpClient());
  }

  @AfterEach
  void stop() {
    zitadel.stop(0);
  }

  @Test
  void anUnknownAddressIsCreatedWithoutVerificationMailAndInvited() {
    answers.put("/v2/users", "{\"result\":[]}");
    answers.put("/v2/users/human", "{\"userId\":\"u-42\"}");

    assertEquals(ZitadelAccounts.Result.INVITED, accounts.prepare("bob.b@example.com"));

    assertEquals(3, calls.size());
    calls.forEach(call -> assertEquals("Bearer pat-secret", call.authorization()));
    JsonNode search = calls.get(0).body().path("queries").get(0).path("emailQuery");
    assertEquals("bob.b@example.com", search.path("emailAddress").asText());
    assertEquals("TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE", search.path("method").asText());

    JsonNode created = calls.get(1).body();
    assertEquals("/v2/users/human", calls.get(1).path());
    assertEquals("org-1", created.path("organization").path("orgId").asText());
    assertEquals("bob.b", created.path("profile").path("givenName").asText());
    assertEquals("bob.b", created.path("profile").path("familyName").asText());
    assertEquals("bob.b@example.com", created.path("email").path("email").asText());
    // the invitation verifies the address; ZITADEL's separate verification mail is suppressed
    assertTrue(created.path("email").has("returnCode"), created.toString());
    assertFalse(created.path("email").has("sendCode"), created.toString());
    assertFalse(created.has("password") || created.has("hashedPassword"), created.toString());

    assertEquals("/v2/users/u-42/invite_code", calls.get(2).path());
    assertEquals("Billery", calls.get(2).body().path("sendCode").path("applicationName").asText());
  }

  @Test
  void anAccountInUseIsLeftAlone() {
    answers.put("/v2/users", "{\"result\":[{\"userId\":\"u-7\",\"state\":\"USER_STATE_ACTIVE\"}]}");

    assertEquals(ZitadelAccounts.Result.EXISTING, accounts.prepare("bob@example.com"));
    assertEquals(1, calls.size());
  }

  @Test
  void anAccountNotSetUpYetGetsAFreshInvitation() {
    answers.put(
        "/v2/users", "{\"result\":[{\"userId\":\"u-7\",\"state\":\"USER_STATE_INITIAL\"}]}");

    assertEquals(ZitadelAccounts.Result.INVITED, accounts.prepare("bob@example.com"));
    assertEquals(2, calls.size());
    assertEquals("/v2/users/u-7/invite_code", calls.get(1).path());
  }

  @Test
  void aRefusalIsReportedNotThrownAndNothingFollowsIt() {
    statuses.put("/v2/users", 403);
    answers.put("/v2/users", "{\"code\":7,\"message\":\"No matching permissions found\"}");

    assertEquals(ZitadelAccounts.Result.FAILED, accounts.prepare("bob@example.com"));
    assertEquals(1, calls.size());
  }

  @Test
  void anAddressZitadelAlreadyHasCountsAsAnAccountInUse() {
    // e.g. a user in another organization, which the token cannot search
    answers.put("/v2/users", "{\"result\":[]}");
    statuses.put("/v2/users/human", 409);

    assertEquals(ZitadelAccounts.Result.EXISTING, accounts.prepare("bob@example.com"));
    assertEquals(2, calls.size());
  }

  @Test
  void anUnreachableProviderIsReportedNotThrown() {
    zitadel.stop(0);
    assertEquals(ZitadelAccounts.Result.FAILED, accounts.prepare("bob@example.com"));
  }

  @Test
  void withoutATokenNothingIsAsked() {
    ZitadelAccounts off = new ZitadelAccounts("", "https://idp.test", " ", "");

    assertFalse(off.enabled());
    assertEquals(ZitadelAccounts.Result.OFF, off.prepare("bob@example.com"));
  }

  @Test
  void aTokenNeedsAnOrganizationAndAnHttpsAddress() {
    assertThrows(
        IllegalStateException.class, () -> new ZitadelAccounts("", "https://idp.test", "pat", " "));
    assertThrows(
        IllegalStateException.class,
        () -> new ZitadelAccounts("http://idp.test", "https://idp.test", "pat", "org"));
    assertTrue(new ZitadelAccounts("", "https://idp.test/", "pat", "org").enabled());
  }
}
