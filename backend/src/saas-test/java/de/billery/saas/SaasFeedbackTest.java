package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Real JWTs, application role and PostgreSQL quotas, with a loopback ntfy receiver. */
class SaasFeedbackTest extends SaasApiTestBase {
  private static final String PATH = "/api/feedback";
  private static final String MESSAGE = "{\"message\":\"Hello\"}";
  private static final List<Notification> RECEIVED = new CopyOnWriteArrayList<>();
  private static HttpServer ntfy;
  private static volatile int response;

  /** What crossed the boundary to the operator. */
  private record Notification(String path, String auth, String body) {}

  @BeforeAll
  static void receiver() throws IOException {
    ntfy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ntfy.createContext(
        "/",
        exchange -> {
          try (exchange) {
            RECEIVED.add(
                new Notification(
                    exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.getResponseHeaders().set("Location", "/elsewhere");
            exchange.sendResponseHeaders(response, -1);
          }
        });
    ntfy.start();
  }

  @DynamicPropertySource
  static void destination(DynamicPropertyRegistry registry) {
    registry.add(
        "billery.saas-feedback.ntfy",
        () -> "http://127.0.0.1:" + ntfy.getAddress().getPort() + "/private-topic");
    registry.add("billery.saas-feedback.ntfy-token", () -> "test-token");
    registry.add("billery.app-version", () -> "1.2.3");
  }

  @AfterAll
  static void stopReceiver() {
    ntfy.stop(0);
  }

  @BeforeEach
  void resetReceiver() {
    response = 200;
    RECEIVED.clear();
  }

  /** A known identity can come back with a different token address. Only the DB address counts. */
  @Test
  void readerChoosesWhetherToShareTheVerifiedAddress() throws Exception {
    String user = userId(token(idpA, "reader", "verified@example.org"));
    member(user, 2, "READER");
    String reader =
        idpA.token("reader", "other@example.org", false, AUDIENCE, Duration.ofMinutes(5));
    assertEquals(
        JSON.readTree("{\"enabled\":true,\"maxLength\":2000}"), get(PATH, reader, 2).json());
    assertEquals(204, post(PATH, reader, 2, MESSAGE).status());
    assertEquals(
        204,
        post(
                PATH,
                reader,
                2,
                "{\"message\":\"Grüße\",\"reply\":true,\"category\":\"idea\",\"language\":\"en\"}")
            .status());
    String header = "Account: " + user + "\nCompany: 2 · Zwei";
    assertEquals(
        List.of(
            new Notification(
                "/private-topic",
                "Bearer test-token",
                header + "\n/settings/help · de · Billery 1.2.3\n\nHello"),
            new Notification(
                "/private-topic",
                "Bearer test-token",
                header
                    + "\nReply: verified@example.org\n/settings/help · en · Billery 1.2.3\nCategory: idea\n\nGrüße")),
        RECEIVED);
  }

  /**
   * Feedback changes no company data: every member may still send it from a closed or suspended
   * company (#174), while every other write there stays refused with {@code saas.tenantReadOnly}.
   */
  @Test
  void feedbackStaysOpenInAClosedOrSuspendedCompanyWhileOtherWritesAreRefused() throws Exception {
    String owner = token(idpA, "closed", "closed@example.org");
    int tenant = signUp(owner, "Closed");
    String reader = token(idpA, "closed-reader", "closed-reader@example.org");
    assertEquals(401, get(PATH, null, tenant).status());
    assertEquals(401, post(PATH, null, tenant, MESSAGE).status());
    assertEquals(403, get(PATH, reader, tenant).status());
    assertEquals(403, post(PATH, reader, tenant, MESSAGE).status());
    member(userId(reader), tenant, "READER");
    String customer = "{\"firstName\":\"A\",\"lastName\":\"B\"}";
    // positive control in the active company
    for (String token : List.of(owner, reader)) {
      Reply state = get(PATH, token, tenant);
      assertEquals(200, state.status());
      assertTrue(state.json().get("enabled").asBoolean());
      assertEquals(204, post(PATH, token, tenant, MESSAGE).status());
    }
    assertEquals(200, post("/api/customers", owner, tenant, customer).status());
    assertEquals(2, RECEIVED.size());
    int sent = RECEIVED.size();
    for (String status : List.of("SUSPENDED", "CLOSED")) {
      admin("UPDATE tenant SET status = '" + status + "' WHERE id = " + tenant);
      for (String token : List.of(owner, reader)) {
        Reply state = get(PATH, token, tenant);
        assertEquals(200, state.status(), status);
        assertTrue(state.json().get("enabled").asBoolean(), status + ": form stays available");
        Reply accepted = post(PATH, token, tenant, MESSAGE);
        assertEquals(204, accepted.status(), status + ": " + accepted.body());
        sent++;
        assertEquals(sent, RECEIVED.size(), status);
      }
      Reply denied = post("/api/customers", owner, tenant, customer);
      assertEquals(403, denied.status(), status);
      assertEquals("saas.tenantReadOnly", denied.json().get("code").asText(), status);
    }
  }

  @Test
  void rejectsIdentityAndUnexpectedDataBeforeCounting() throws Exception {
    String owner = token(idpA, "input", "input@example.org");
    int tenant = signUp(owner, "Input");
    for (String extra :
        List.of(
            "\"userId\":123",
            "\"tenantId\":2",
            "\"companyName\":\"Zwei\"",
            "\"email\":\"spoof@example.org\"",
            "\"customer\":{}",
            "\"invoiceId\":1",
            "\"page\":\"/invoices/2\"",
            "\"reply\":\"true\"",
            "\"reply\":1",
            "\"reply\":false,\"reply\":true",
            "\"category\":\"other\"",
            "\"language\":\"other\"")) {
      assertEquals(
          400, post(PATH, owner, tenant, "{\"message\":\"Hello\"," + extra + "}").status(), extra);
    }
    for (String body :
        List.of(
            "",
            "null",
            "[]",
            "{",
            MESSAGE + "{}",
            "{\"message\":\"  \"}",
            "{\"message\":\"" + "a".repeat(2001) + "\"}")) {
      assertEquals(400, post(PATH, owner, tenant, body).status());
    }
    assertEquals(413, post(PATH, owner, tenant, "x".repeat(16385)).status());
    assertEquals(
        413, post(PATH, owner, tenant, "{\"message\":\"" + "界".repeat(2000) + "\"}").status());
    assertTrue(RECEIVED.isEmpty());
    assertEquals(
        204, post(PATH, owner, tenant, "{\"message\":\"" + "a".repeat(2000) + "\"}").status());
  }

  @Test
  void accountQuotaSpansCompaniesAndOnlyOneSlotExpires() throws Exception {
    String account = token(idpA, "multi", "multi@example.org");
    int first = signUp(account, "First");
    int second = signUp(account, "Second");
    for (int i = 0; i < 5; i++) {
      assertEquals(204, post(PATH, account, first, MESSAGE).status());
    }
    assertLimited(post(PATH, account, second, MESSAGE));
    admin(
        "UPDATE daily_quota SET window_start = CURRENT_TIMESTAMP - INTERVAL '25 hours'"
            + " WHERE quota = 'feedback' AND scope = 'user' AND quota_key = '"
            + userId(account)
            + ":0'");
    assertEquals(204, post(PATH, account, second, MESSAGE).status());
    assertLimited(post(PATH, account, first, MESSAGE));
    assertEquals(6, RECEIVED.size());
  }

  @Test
  void companyLimitIsSharedAcrossRolesAndDoesNotChargeRefusals() throws Exception {
    String owner = token(idpA, "shared", "shared@example.org");
    int company = signUp(owner, "Shared");
    List<String> users = new ArrayList<>();
    users.add(owner);
    for (String role : List.of("ADMIN", "ACCOUNTANT", "READER", "READER")) {
      String name = "shared-" + users.size();
      String token = token(idpA, name, name + "@example.org");
      member(userId(token), company, role);
      users.add(token);
    }
    for (String token : users.subList(0, 4)) {
      for (int i = 0; i < 5; i++) {
        assertEquals(204, post(PATH, token, company, MESSAGE).status());
      }
      assertLimited(post(PATH, token, company, MESSAGE));
    }
    assertLimited(post(PATH, users.getLast(), company, MESSAGE));
    assertEquals(20, RECEIVED.size());
  }

  private static void assertLimited(Reply reply) throws IOException {
    assertEquals(429, reply.status());
    assertEquals("feedback.limit", reply.json().get("code").asText());
  }

  @Test
  void noRedirectsOrSecretsInDeliveryErrors() throws Exception {
    String owner = token(idpA, "failure", "failure@example.org");
    int tenant = signUp(owner, "Failure");
    response = 307;
    Reply rejected = post(PATH, owner, tenant, MESSAGE);
    assertEquals(502, rejected.status());
    assertEquals("feedback.failed", rejected.json().get("code").asText());
    assertFalse(rejected.body().contains("private-topic"));
    assertFalse(rejected.body().contains("test-token"));
    assertEquals(1, RECEIVED.size());
  }
}
