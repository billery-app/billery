package de.billery.saas.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import de.billery.saas.identity.InvitationAccounts.Result;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The calls to ZITADEL's user service v2 for an invited address, against a local stand-in that
 * records each request and answers from a table (field names checked against {@code
 * @zitadel/proto}).
 */
class ZitadelAccountsTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  /** One request the stand-in received. */
  private record Call(String method, String path, String authorization, JsonNode body) {}

  private final List<Call> calls = new ArrayList<>();
  private final Map<String, String> answers = new HashMap<>();
  private final Map<String, Integer> statuses = new HashMap<>();
  private String afterConflict;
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
                  exchange.getRequestMethod(),
                  path,
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  JSON.readTree(exchange.getRequestBody())));
          if ("/v2/users/human".equals(path) && afterConflict != null) {
            answers.put("/v2/users", afterConflict);
          }
          byte[] body = answers.getOrDefault(path, "{}").getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(statuses.getOrDefault(path, 200), body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    zitadel.start();
    accounts =
        new ZitadelAccounts(
            URI.create("http://127.0.0.1:" + zitadel.getAddress().getPort() + "/"),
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

    assertEquals(Result.INVITED, accounts.prepare("bob.b@example.com"));

    assertEquals(3, calls.size());
    calls.forEach(call -> assertEquals("Bearer pat-secret", call.authorization()));
    JsonNode search = calls.get(0).body().path("queries").get(0).path("emailQuery");
    assertEquals("bob.b@example.com", search.path("emailAddress").asText());
    assertEquals("TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE", search.path("method").asText());

    assertEquals(
        "org-1",
        calls.getFirst().body().at("/queries/1/organizationIdQuery/organizationId").asText());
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

  private static final String METHODS = "/v2/users/u-7/authentication_methods";
  private static final String INVITE = "/v2/users/u-7/invite_code";
  private static final String ACTIVE =
      "{\"result\":[{\"userId\":\"u-7\",\"state\":\"USER_STATE_ACTIVE\"}]}";

  @ParameterizedTest
  @ValueSource(strings = {"PASSWORD", "PASSKEY", "IDP"})
  void establishedSignInIsLeftAlone(String method) {
    answers.put("/v2/users", ACTIVE);
    answers.put(METHODS, "{\"authMethodTypes\":[\"AUTHENTICATION_METHOD_TYPE_" + method + "\"]}");

    assertEquals(Result.READY, accounts.prepare("bob@example.com"));
    assertEquals(2, calls.size());
    assertEquals("GET", calls.get(1).method());
    assertEquals(METHODS, calls.get(1).path());
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER_STATE_ACTIVE", "USER_STATE_INITIAL"})
  void noSignInMethodGetsAFreshInvitation(String state) {
    answers.put("/v2/users", ACTIVE.replace("USER_STATE_ACTIVE", state));
    answers.put(METHODS, "{\"authMethodTypes\":[]}");

    assertEquals(Result.INVITED, accounts.prepare("bob@example.com"));
    assertEquals(INVITE, calls.get(2).path());
    assertEquals("POST", calls.get(2).method());
  }

  @Test
  void retryAfterUserCreationButFailedInviteUsesExistingV2User() {
    answers.put("/v2/users", "{\"result\":[]}");
    answers.put("/v2/users/human", "{\"userId\":\"u-7\"}");
    statuses.put(INVITE, 500);
    assertEquals(Result.FAILED, accounts.prepare("bob@example.com"));

    answers.put("/v2/users", ACTIVE);
    answers.put(METHODS, "{\"details\":{\"totalResult\":0}}");
    statuses.remove(INVITE);
    assertEquals(Result.INVITED, accounts.prepare("bob@example.com"));
    assertEquals(
        List.of("/v2/users", "/v2/users/human", INVITE, "/v2/users", METHODS, INVITE),
        calls.stream().map(Call::path).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"USER_STATE_LOCKED", "USER_STATE_INACTIVE"})
  void disabledAccountsAreNotInvited(String state) {
    answers.put("/v2/users", ACTIVE.replace("USER_STATE_ACTIVE", state));
    assertEquals(Result.UNAVAILABLE, accounts.prepare("bob@example.com"));
    assertEquals(1, calls.size());
  }

  @Test
  void aFailedMethodLookupIsNotAnEmptyList() {
    answers.put("/v2/users", ACTIVE);
    statuses.put(METHODS, 403);
    assertEquals(Result.FAILED, accounts.prepare("bob@example.com"));
    assertEquals(2, calls.size());
  }

  @Test
  void aRefusalIsReportedNotThrownAndNothingFollowsIt() {
    statuses.put("/v2/users", 403);
    answers.put("/v2/users", "{\"code\":7,\"message\":\"No matching permissions found\"}");

    assertEquals(Result.FAILED, accounts.prepare("bob@example.com"));
    assertEquals(1, calls.size());
  }

  @Test
  void conflictWithoutVisibleAccountIsNotSuccess() {
    answers.put("/v2/users", "{\"result\":[]}");
    statuses.put("/v2/users/human", 409);
    assertEquals(Result.FAILED, accounts.prepare("bob@example.com"));
    assertEquals(
        List.of("/v2/users", "/v2/users/human", "/v2/users"),
        calls.stream().map(Call::path).toList());
  }

  @Test
  void conflictUsesTheSameMethodCheckWhenTheUserBecomesVisible() {
    answers.put("/v2/users", "{\"result\":[]}");
    statuses.put("/v2/users/human", 409);
    afterConflict = ACTIVE;
    answers.put(METHODS, "{\"authMethodTypes\":[]}");
    assertEquals(Result.INVITED, accounts.prepare("bob@example.com"));
    assertEquals(
        List.of("/v2/users", "/v2/users/human", "/v2/users", METHODS, INVITE),
        calls.stream().map(Call::path).toList());
  }

  @Test
  void anUnreachableProviderIsReportedNotThrown() {
    zitadel.stop(0);
    assertEquals(Result.FAILED, accounts.prepare("bob@example.com"));
  }
}
