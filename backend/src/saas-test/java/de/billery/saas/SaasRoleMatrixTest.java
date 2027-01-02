package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Roles inside one tenant, for every endpoint of the API (threat model T6, G3).
 *
 * <p>{@link SaasIsolationTest} proves that a user cannot reach another tenant's data. This test
 * covers the other axis: what the five roles of <b>one</b> tenant may do (#168). One tenant has an
 * owner, an admin, a bookkeeper, a tax adviser ({@code ACCOUNTANT}) and a reader; every endpoint is
 * called with each of them and the answer must match the table below:
 *
 * <ul>
 *   <li>a role the table <b>allows</b> must not be refused (not 401, not 403; the request itself
 *       may fail for other reasons, the placeholders are not real ids);
 *   <li>a role the table <b>denies</b> must get exactly 403; a write refused to a read-only role
 *       (tax adviser, reader) carries the code {@code saas.roleReadOnly}.
 * </ul>
 *
 * Every denied cell sits in a row where at least one role is allowed, so the same request is known
 * to get past the role check for someone. A guard test fails for any {@code /api} endpoint that is
 * not in the table: a new endpoint needs a decision about who may call it.
 *
 * <p>Expectations in one place:
 *
 * <pre>
 *                             owner  admin  bookkeeper  tax adviser  reader
 * FEEDBACK     (contact)        yes    yes     yes         yes          yes
 * READ         (read data)      yes    yes     yes         yes          yes
 * GOBD_EXPORT  (all documents)  yes    yes     yes         yes          no
 * AUDIT_PACKAGE (tax audit)     yes    yes     no          yes          no
 * WRITE        (change data)    yes    yes     yes         no           no   (the filter: read-only
 *                                                                              roles only read)
 * MANAGERS     (members,        yes    yes     no          no           no   (MemberService,
 *               invitations,                                                   InvitationService,
 *               settings, mail                                                 ManagerAccess)
 *               accounts, company
 *               profile, company
 *               templates, the
 *               Verfahrensdokumentation
 *               on its own)
 * OWNER_ONLY   (close tenant,   yes    no      no          no           no   (TenantProvisioningService,
 *               accept new                                                     LegalAcceptance)
 *               terms)
 * </pre>
 *
 * {@code PUT} / {@code DELETE /api/templates/{id}} stay in WRITE: a bookkeeper edits the layout of
 * a single document (a document-specific template); that a company template is refused to it is
 * covered with real templates by {@code SaasBookkeeperTest}.
 *
 * <p>Removing oneself ({@code DELETE /api/tenant/members/<own id>}) is open to every role and is
 * covered by {@code SaasApiTest#membersAreManagedByRoleAndTheLastOwnerStays}.
 */
@TestPropertySource(properties = "billery.saas-feedback.ntfy=")
class SaasRoleMatrixTest extends SaasApiTestBase {

  /** The tenant of this test (created by the base class). */
  private static final int TENANT = 2;

  /** The five roles, in the order of the table. */
  private enum Who {
    OWNER,
    ADMIN,
    BOOKKEEPER,
    ACCOUNTANT,
    READER
  }

  /** What each group of endpoints allows. */
  private static final Set<Who> ALL = EnumSet.allOf(Who.class);

  private static final Set<Who> EXPORTERS =
      Set.of(Who.OWNER, Who.ADMIN, Who.BOOKKEEPER, Who.ACCOUNTANT);

  /** The tax audit package (#75): the tax adviser prepares the audit, a bookkeeper does not. */
  private static final Set<Who> AUDITORS = Set.of(Who.OWNER, Who.ADMIN, Who.ACCOUNTANT);

  private static final Set<Who> WRITERS = Set.of(Who.OWNER, Who.ADMIN, Who.BOOKKEEPER);

  /** The roles that only read: the tenant filter refuses their writes. */
  private static final Set<Who> READ_ONLY = Set.of(Who.ACCOUNTANT, Who.READER);

  private static final Set<Who> MANAGERS = Set.of(Who.OWNER, Who.ADMIN);
  private static final Set<Who> OWNER = Set.of(Who.OWNER);

  /** Personal feedback is the only POST here that every member may send. */
  private static final String FEEDBACK = "POST /api/feedback";

  /** Endpoints that read tenant data: every role. */
  private static final Set<String> READ =
      Set.of(
          "GET /api/recurring-plans",
          "GET /api/tenant/legal",
          "GET /api/feedback",
          "GET /api/snippets",
          "GET /api/service-packages",
          "GET /api/service-packages/{id}",
          "GET /api/articles",
          "GET /api/articles/{id}",
          "GET /api/customers/page",
          "GET /api/customers/{id}",
          "GET /api/customers/{id}/documents",
          "GET /api/customers/{id}/items",
          "GET /api/customers/{id}/last-prices",
          "GET /api/unbilled",
          "GET /api/catalog/companions",
          "GET /api/customers/{id}/summary",
          "GET /api/equipment",
          "GET /api/equipment/summary",
          "GET /api/equipment/{id}/usage",
          "GET /api/invoices/next-number",
          "GET /api/invoices/page",
          "GET /api/invoices/statistics",
          "GET /api/invoices/post-calculations",
          "GET /api/invoices/{id}/post-calculation",
          "GET /api/invoices/{id}",
          "GET /api/invoices/{id}/billing",
          "GET /api/invoices/{id}/dunnings",
          "GET /api/invoices/{id}/history",
          "GET /api/invoices/{id}/mail",
          "GET /api/invoices/{id}/payments",
          "GET /api/invoices/{id}/pdf",
          "GET /api/invoices/{id}/girocode",
          "GET /api/invoices/{id}/xrechnung",
          "GET /api/invoices/{id}/export",
          "GET /api/invoices/{id}/xrechnung/check",
          "GET /api/mail/accounts",
          "GET /api/mail/settings",
          "GET /api/settings/number-schemes",
          "GET /api/settings/dunning",
          "GET /api/owners",
          "GET /api/owners/primary",
          "GET /api/search",
          "GET /api/services",
          "GET /api/services/{id}",
          "GET /api/templates",
          "GET /api/templates/by-type/{documentTypeId}",
          "GET /api/templates/default/{documentTypeId}",
          "GET /api/templates/{id}");

  /** The GoBD export downloads every document of the company: not for a reader. */
  private static final Set<String> GOBD_EXPORT = Set.of("GET /api/export/gobd");

  /**
   * Endpoints that change data or render with a request body: owner, admin and bookkeeper. A tax
   * adviser and a reader are refused by the tenant filter for every method but GET, also where the
   * call itself would be harmless (preview, export, variable check).
   */
  static final Set<String> WRITE =
      Set.of(
          "POST /api/recurring-plans",
          "PUT /api/recurring-plans/{id}",
          "DELETE /api/recurring-plans/{id}",
          "POST /api/recurring-plans/seen",
          "POST /api/snippets",
          "PUT /api/snippets/{id}",
          "DELETE /api/snippets/{id}",
          "POST /api/service-packages",
          "PUT /api/service-packages/{id}",
          "DELETE /api/service-packages/{id}",
          "DELETE /api/articles/{id}",
          "DELETE /api/customers/{id}",
          "DELETE /api/equipment/{id}",
          "DELETE /api/invoices/{id}",
          "DELETE /api/services/{id}",
          "DELETE /api/templates/{id}",
          "PATCH /api/invoices/{id}/status",
          "POST /api/articles",
          "POST /api/customers",
          "POST /api/documents/import",
          "POST /api/equipment",
          "POST /api/invoices",
          "POST /api/invoices/{id}/archive",
          "POST /api/invoices/{id}/billing",
          "POST /api/invoices/{id}/cancel",
          "POST /api/invoices/{id}/clone",
          "POST /api/invoices/{id}/convert",
          "POST /api/invoices/{id}/revise",
          "POST /api/unbilled",
          "PUT /api/unbilled/{id}",
          "DELETE /api/unbilled/{id}",
          "POST /api/unbilled/timer",
          "POST /api/unbilled/{id}/stop",
          "POST /api/catalog/price-adjustment",
          "POST /api/invoices/{id}/dunnings",
          "POST /api/invoices/{id}/mail",
          "POST /api/invoices/{id}/payments",
          "POST /api/invoices/{id}/payments/full",
          "POST /api/invoices/{id}/payments/{paymentId}/reverse",
          "POST /api/invoices/{id}/unarchive",
          "POST /api/services",
          "POST /api/templates/from-document/{documentId}",
          "POST /api/templates/preview",
          "POST /api/templates/{id}/export",
          "POST /api/tour/cleanup",
          "POST /api/upload",
          "PUT /api/articles/{id}",
          "PUT /api/customers/{id}",
          "PUT /api/equipment/{id}",
          "PUT /api/invoices/{id}",
          "PUT /api/services/{id}",
          "PUT /api/templates/{id}");

  /**
   * Members and invitations: owner and admin only, the other roles may not even list. The company's
   * settings (mail accounts, mail templates, number schemes, dunning levels), its profile
   * (including the IBAN and the logo) and its company templates: owner and admin change them
   * (everyone reads them, the send dialog lists the accounts).
   */
  private static final Set<String> MANAGERS_ONLY =
      Set.of(
          "POST /api/owners",
          "PUT /api/owners/{id}",
          "DELETE /api/owners/{id}",
          "POST /api/templates",
          "POST /api/templates/{id}/set-default",
          "DELETE /api/mail/accounts/{id}",
          "POST /api/mail/accounts",
          "POST /api/mail/accounts/{id}/default",
          "POST /api/mail/accounts/{id}/test",
          "PUT /api/mail/accounts/{id}",
          "PUT /api/mail/templates",
          "PUT /api/settings/number-schemes",
          "PUT /api/settings/dunning",
          "DELETE /api/tenant/invitations/{id}",
          "DELETE /api/tenant/members/{userId}",
          "GET /api/export/procedure-documentation",
          "GET /api/tenant/audit",
          "GET /api/tenant/invitations",
          "GET /api/tenant/members",
          "POST /api/tenant/invitations",
          "PUT /api/tenant/members/{userId}");

  /** Closing the tenant: the owner. */
  private static final Set<String> OWNER_ONLY =
      Set.of(
          "POST /api/tenant/close",
          "POST /api/tenant/legal/accept",
          "GET /api/company/export",
          "POST /api/company/export",
          "POST /api/company/import");

  /** The tax audit package (#75) with the documents, their history and the member list. */
  private static final Set<String> AUDIT_PACKAGE = Set.of("GET /api/export/audit-package");

  /** Endpoints that act for the signed-in user alone: no tenant, so no role. */
  private static final Set<String> NO_ROLE =
      Set.of(
          "GET /api/config",
          "GET /api/health",
          "GET /api/health/ready",
          "GET /api/about/licenses",
          "GET /api/me",
          "GET /api/preferences",
          "PUT /api/preferences",
          "POST /api/invitations/{id}/accept",
          "POST /api/tenants");

  @Autowired RequestMappingHandlerMapping mappings;

  private final Map<Who, String> tokens = new EnumMap<>(Who.class);

  /**
   * Creates the five users of the tenant once. Each role must be accepted by the database first
   * (the check constraint of {@code tenant_member}), so a missing role fails here as an assertion.
   */
  private void ensureUsers() throws Exception {
    for (Who who : Who.values()) {
      ensureUser(who);
    }
  }

  /** Creates one user of the tenant with the given role (once). */
  private String ensureUser(Who who) throws Exception {
    if (tokens.containsKey(who)) {
      return tokens.get(who);
    }
    String name = who.name().toLowerCase(java.util.Locale.ROOT);
    String token = token(idpA, "matrix-" + name, "matrix-" + name + "@example.com");
    String userId = userId(token);
    assertDoesNotThrow(
        () -> member(userId, TENANT, who.name()), "the database accepts the role " + who);
    tokens.put(who, token);
    return token;
  }

  /** The table: for every endpoint the roles that may call it. */
  private static Map<String, Set<Who>> table() {
    Map<String, Set<Who>> table = new LinkedHashMap<>();
    table.put(FEEDBACK, ALL);
    READ.forEach(endpoint -> table.put(endpoint, ALL));
    WRITE.forEach(endpoint -> table.put(endpoint, WRITERS));
    GOBD_EXPORT.forEach(endpoint -> table.put(endpoint, EXPORTERS));
    MANAGERS_ONLY.forEach(endpoint -> table.put(endpoint, MANAGERS));
    OWNER_ONLY.forEach(endpoint -> table.put(endpoint, OWNER));
    AUDIT_PACKAGE.forEach(endpoint -> table.put(endpoint, AUDITORS));
    return table;
  }

  @Test
  void everyApiEndpointHasARoleRule() {
    Set<String> inApplication = new TreeSet<>();
    for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
      if (info.getPathPatternsCondition() == null) {
        continue;
      }
      for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
        if (!pattern.startsWith("/api/")) {
          continue;
        }
        Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
        assertFalse(methods.isEmpty(), pattern + " has no explicit HTTP method");
        for (RequestMethod method : methods) {
          inApplication.add(method + " " + pattern);
        }
      }
    }
    Set<String> declared = new TreeSet<>(table().keySet());
    declared.addAll(NO_ROLE);

    Set<String> missing = new TreeSet<>(inApplication);
    missing.removeAll(declared);
    Set<String> stale = new TreeSet<>(declared);
    stale.removeAll(inApplication);
    assertTrue(
        missing.isEmpty(),
        "endpoints without a role rule (add them to READ, GOBD_EXPORT, AUDIT_PACKAGE, WRITE,"
            + " MANAGERS_ONLY,"
            + " OWNER_ONLY or NO_ROLE):\n"
            + String.join("\n", missing));
    assertTrue(
        stale.isEmpty(), "listed here but not in the application:\n" + String.join("\n", stale));
    int listed =
        1
            + READ.size()
            + GOBD_EXPORT.size()
            + WRITE.size()
            + MANAGERS_ONLY.size()
            + OWNER_ONLY.size()
            + AUDIT_PACKAGE.size();
    assertEquals(listed, table().size(), "an endpoint is listed in two groups");
  }

  @Test
  void everyRoleIsAllowedOrRefusedExactlyAsTheTableSays() throws Exception {
    ensureUsers();
    List<String> problems = new ArrayList<>();
    int allowedCells = 0;
    int deniedCells = 0;
    for (Map.Entry<String, Set<Who>> row : table().entrySet()) {
      String endpoint = row.getKey();
      for (Who who : Who.values()) {
        boolean allowed = row.getValue().contains(who);
        Reply reply = send(endpoint, tokens.get(who));
        // Only status and code: an allowed export answers with a ZIP, never printed.
        String answer = reply.status() + " " + code(reply);
        if (allowed) {
          allowedCells++;
          if (reply.status() == 401 || reply.status() == 403) {
            problems.add(who + " is refused on " + endpoint + ": " + answer);
          }
        } else {
          deniedCells++;
          if (reply.status() != 403) {
            problems.add(who + " should get 403 on " + endpoint + " but got " + answer);
          } else if (READ_ONLY.contains(who)
              && !endpoint.startsWith("GET ")
              && !"saas.roleReadOnly".equals(code(reply))) {
            problems.add(
                who + " should get saas.roleReadOnly on " + endpoint + " but got " + answer);
          }
        }
        reopenTenant();
      }
    }
    assertTrue(problems.isEmpty(), String.join("\n", problems));
    assertTrue(allowedCells > 0 && deniedCells > 0, "the table must allow and deny something");
  }

  @Test
  void disabledFeedbackDoesNotAcceptMessagesEvenFromAnOwner() throws Exception {
    String owner = ensureUser(Who.OWNER);
    assertFalse(get("/api/feedback", owner, TENANT).json().get("enabled").asBoolean());
    Reply reply = post("/api/feedback", owner, TENANT, "{\"message\":\"Test\"}");
    assertEquals(404, reply.status());
    assertEquals("notFound.feedback", reply.json().get("code").asText());
  }

  @Test
  void aReadOnlyRoleNeverWritesABookkeeperNeverManagesAndAReaderNeverExportsTheCompany() {
    // The table, restated as the rules people rely on, so changing the table cannot loosen them
    // without this test saying so.
    for (Map.Entry<String, Set<Who>> row : table().entrySet()) {
      boolean read = row.getKey().startsWith("GET ");
      if (!read && !FEEDBACK.equals(row.getKey())) {
        for (Who readOnly : READ_ONLY) {
          assertFalse(row.getValue().contains(readOnly), readOnly + " writes on " + row.getKey());
        }
      }
      if (MANAGERS_ONLY.contains(row.getKey()) || OWNER_ONLY.contains(row.getKey())) {
        for (Who who : List.of(Who.BOOKKEEPER, Who.ACCOUNTANT, Who.READER)) {
          assertFalse(row.getValue().contains(who), who + " manages " + row.getKey());
        }
      }
    }
    for (String export : List.of("GET /api/export/gobd", "GET /api/company/export")) {
      assertFalse(table().get(export).contains(Who.READER), "a reader exports on " + export);
    }
    assertEquals(ALL, table().get(FEEDBACK));
    assertEquals(EXPORTERS, table().get("GET /api/export/gobd"));
    assertEquals(MANAGERS, table().get("GET /api/tenant/members"));
    for (String profile :
        List.of(
            "POST /api/owners",
            "PUT /api/owners/{id}",
            "DELETE /api/owners/{id}",
            "POST /api/templates",
            "POST /api/templates/{id}/set-default")) {
      assertEquals(MANAGERS, table().get(profile), profile);
    }
    assertEquals(WRITERS, table().get("POST /api/catalog/price-adjustment"));
    assertEquals(WRITERS, table().get("POST /api/templates/from-document/{documentId}"));
    assertEquals(WRITERS, table().get("POST /api/upload"));
    assertEquals(OWNER, table().get("POST /api/tenant/close"));
  }

  @Test
  void theEndpointsWithoutARoleNeedASignInExceptTheTwoOpenOnes() throws Exception {
    // Open to everyone: the sign-in page asks for the mode, the proxy asks for the health.
    assertEquals(200, call("GET", "/api/health", null, null, null).status());
    assertEquals(200, call("GET", "/api/config", null, null, null).status());
    // Everything else without a role is for a signed-in user, whatever tenant or role they have.
    String uuid = UUID.randomUUID().toString();
    assertEquals(401, call("GET", "/api/me", null, null, null).status(), "anonymous /api/me");
    assertEquals(
        401,
        call("POST", "/api/tenants", null, null, "{\"name\":\"Anonymous\"}").status(),
        "anonymous sign-up");
    assertEquals(
        401,
        call("POST", "/api/invitations/" + uuid + "/accept", null, null, null).status(),
        "anonymous accept");
    ensureUsers();
    for (Who who : Who.values()) {
      String token = tokens.get(who);
      assertEquals(200, call("GET", "/api/me", token, null, null).status(), who + " /api/me");
      // An empty name is refused by the service (400), after the sign-in check and without
      // creating a tenant.
      assertEquals(
          400,
          call("POST", "/api/tenants", token, null, "{\"name\":\"\"}").status(),
          who + " sign-up with an empty name");
      assertEquals(
          404,
          call("POST", "/api/invitations/" + uuid + "/accept", token, null, null).status(),
          who + " accept of an unknown invitation");
    }
  }

  /**
   * #75: the package (also with {@code documents=false}) and the Verfahrensdokumentation, as DOCX
   * by default and in both formats. The tax adviser gets the package (decided in #168) but not the
   * document on its own; bookkeepers and readers get neither, exactly 403. Messages name role,
   * endpoint and status, never the answer.
   */
  @Test
  void managersGetTheTaxAuditDocumentsAndTheTaxAdviserGetsThePackage() throws Exception {
    ensureUsers();
    assertEquals(AUDITORS, table().get("GET /api/export/audit-package"));
    assertEquals(MANAGERS, table().get("GET /api/export/procedure-documentation"));
    List<String> problems = new ArrayList<>();
    for (String format : new String[] {"", "&format=docx", "&format=odt"}) {
      List<String> paths =
          List.of(
              "/api/export/audit-package?from=2026-01-01&to=2026-12-31&documents=false" + format,
              "/api/export/procedure-documentation?x=1" + format);
      for (String path : paths) {
        String endpoint = path.substring(0, path.indexOf('?')) + " " + format;
        for (Who who : Who.values()) {
          int status = get(path, tokens.get(who), TENANT).status();
          boolean allowed = (path.contains("audit-package") ? AUDITORS : MANAGERS).contains(who);
          if (allowed && status != 200) {
            problems.add(who + " " + endpoint + ": " + status + " statt 200");
          }
          if (!allowed && status != 403) {
            problems.add(who + " " + endpoint + ": " + status + " statt 403");
          }
        }
      }
    }
    assertTrue(problems.isEmpty(), String.join("\n", problems));
  }

  // ---- requests --------------------------------------------------------------------------

  /** The error code of a JSON error answer, "-" for any other answer (a ZIP, a PDF, a list). */
  private static String code(Reply reply) {
    try {
      com.fasterxml.jackson.databind.JsonNode json = reply.json();
      return json.isObject() && json.hasNonNull("code") ? json.get("code").asText() : "-";
    } catch (java.io.IOException e) {
      return "-";
    }
  }

  private Reply send(String endpoint, String token) throws Exception {
    String[] parts = endpoint.split(" ", 2);
    return call(parts[0], path(parts[1]) + query(endpoint), token, TENANT, body(endpoint));
  }

  /**
   * A concrete path for a pattern. The ids are placeholders: a role check happens before the id is
   * looked up, and an allowed role then gets 400 or 404, never 403.
   */
  private static String path(String pattern) {
    String uuid = UUID.randomUUID().toString();
    return pattern
        .replace("{userId}", uuid)
        .replace("/api/tenant/invitations/{id}", "/api/tenant/invitations/" + uuid)
        .replaceAll("\\{[A-Za-z]+\\}", "0");
  }

  /** Query parameters an endpoint needs to answer at all. */
  private static String query(String endpoint) {
    return "GET /api/export/audit-package".equals(endpoint)
        ? "?from=2026-01-01&to=2026-12-31&documents=false"
        : "";
  }

  /** A minimal body where the service reads it before the role check. */
  private static String body(String endpoint) {
    return switch (endpoint) {
      case "POST /api/tenant/invitations" ->
          "{\"email\":\"matrix-invited@example.com\",\"role\":\"READER\"}";
      case "PUT /api/tenant/members/{userId}" -> "{\"role\":\"READER\"}";
      case "PUT /api/settings/dunning" -> "[]"; // a list: an object never reaches the role check
      // a list: an object would fail to bind (400) before the role check
      case "PUT /api/settings/number-schemes" -> "[]";
      case "POST /api/tenant/close",
          "DELETE /api/tenant/members/{userId}",
          "DELETE /api/tenant/invitations/{id}" ->
          null;
      default -> endpoint.startsWith("GET ") || endpoint.startsWith("DELETE ") ? null : "{}";
    };
  }

  /** The owner's call to close the tenant must not turn every later row into a 403. */
  private void reopenTenant() throws SQLException {
    admin("UPDATE tenant SET status = 'ACTIVE' WHERE id = " + TENANT);
  }
}
