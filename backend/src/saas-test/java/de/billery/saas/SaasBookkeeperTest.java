package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The bookkeeper (#168, {@code BOOKKEEPER}) with real data and the concrete success status of every
 * request: it works with the documents from the draft to the dunning, adjusts the layout of a
 * single document, and leaves the company profile and the company templates to the owners and
 * administrators. {@link SaasRoleMatrixTest} is the access matrix with placeholder ids; this class
 * proves that the newly allowed requests succeed.
 */
class SaasBookkeeperTest extends SaasApiTestBase {

  private static String owner;
  private static String admin;
  private static String bookkeeper;
  private static int tenant;
  private static int ownerId;

  private static final String COMPANY =
      "{\"firstName\":\"O\",\"lastName\":\"W\",\"companyName\":\"Buchhaltung GmbH\","
          + "\"companyType\":\"GmbH\",\"postalCode\":\"12345\",\"city\":\"Berlin\","
          + "\"street\":\"Weg\",\"houseNumber\":1,\"email\":\"o@x.de\","
          + "\"taxId\":\"DE123456789\",\"iban\":\"DE02120300000000202051\","
          + "\"isSmallBusiness\":false}";

  /** One company with an owner, an administrator and a bookkeeper (once per class). */
  private void ensureCompany() throws Exception {
    if (bookkeeper != null) {
      return;
    }
    String ownerToken = token(idpA, "bk-owner", "bk-owner@example.com");
    int company = signUp(ownerToken, "Buchhaltung GmbH");
    Reply profile = post("/api/owners", ownerToken, company, COMPANY);
    assertEquals(200, profile.status(), profile.body());
    String adminToken = token(idpA, "bk-admin", "bk-admin@example.com");
    member(userId(adminToken), company, "ADMIN");
    String bookkeeperToken = token(idpA, "bk-books", "bk-books@example.com");
    String bookkeeperId = userId(bookkeeperToken);
    assertDoesNotThrow(
        () -> member(bookkeeperId, company, "BOOKKEEPER"), "the database accepts BOOKKEEPER");
    owner = ownerToken;
    admin = adminToken;
    tenant = company;
    ownerId = profile.json().get("id").asInt();
    bookkeeper = bookkeeperToken;
  }

  @Test
  void aBookkeeperWorksWithTheDocumentsFromTheDraftToTheDunning() throws Exception {
    ensureCompany();
    int customer =
        expect(200, post("/api/customers", bookkeeper, tenant, customerJson())).get("id").asInt();
    int invoice =
        expect(200, post("/api/invoices", bookkeeper, tenant, invoiceJson(customer, "Pos")))
            .get("id")
            .asInt();
    expect(
        200,
        call(
            "PUT",
            "/api/invoices/" + invoice,
            bookkeeper,
            tenant,
            invoiceJson(customer, "Pos geändert")));
    expect(
        200,
        call(
            "PATCH",
            "/api/invoices/" + invoice + "/status",
            bookkeeper,
            tenant,
            "{\"documentStatusId\":2}"));

    int account =
        expect(
                201,
                post(
                    "/api/mail/accounts",
                    owner,
                    tenant,
                    "{\"name\":\"Konto\",\"host\":\"127.0.0.1\",\"port\":"
                        + smtp.port()
                        + ",\"security\":\"NONE\",\"fromAddress\":\"rechnung@example.com\"}"))
            .get("id")
            .asInt();
    int before = smtp.received().size();
    expect(
        200,
        post(
            "/api/invoices/" + invoice + "/mail",
            bookkeeper,
            tenant,
            "{\"accountId\":"
                + account
                + ",\"to\":[\"kunde@example.com\"],"
                + "\"subject\":\"Rechnung {{rechnungsnummer}}\",\"text\":\"Anbei\"}"));
    assertEquals(before + 1, smtp.received().size(), "the bookkeeper's mail went out");

    expect(
        200,
        post(
            "/api/invoices/" + invoice + "/payments",
            bookkeeper,
            tenant,
            "{\"paymentDate\":\"2026-04-01\",\"amount\":1.00,\"paymentMethod\":\"Bank\","
                + "\"reference\":\"Teil\",\"notes\":\"\"}"));
    expect(
        200,
        post(
            "/api/invoices/" + invoice + "/dunnings",
            bookkeeper,
            tenant,
            "{\"stage\":0,\"dueDate\":\"2099-01-01\",\"text\":\"Bitte zahlen\"}"));

    int source =
        expect(200, post("/api/invoices", bookkeeper, tenant, invoiceJson(customer, "Abo")))
            .get("id")
            .asInt();
    expect(
        200,
        post(
            "/api/recurring-plans",
            bookkeeper,
            tenant,
            "{\"sourceInvoiceId\":"
                + source
                + ",\"intervalMonths\":1,\"startDate\":\"2027-01-01\"}"));

    int cancelled =
        expect(200, post("/api/invoices", bookkeeper, tenant, invoiceJson(customer, "Storno")))
            .get("id")
            .asInt();
    expect(
        200,
        call(
            "PATCH",
            "/api/invoices/" + cancelled + "/status",
            bookkeeper,
            tenant,
            "{\"documentStatusId\":2}"));
    expect(200, post("/api/invoices/" + cancelled + "/cancel", bookkeeper, tenant, "{}"));

    JsonNode imported = expect(200, importDocument(bookkeeper, tenant));
    assertEquals("Fußzeile", imported.get("sections").get(0).get("heading").asText());
    expect(200, upload(bookkeeper, tenant, PNG));

    Reply export =
        get("/api/export/gobd?from=2026-01-01&to=2026-12-31&documents=false", bookkeeper, tenant);
    // Only status and code: the answer is a ZIP.
    assertEquals(200, export.status(), "GoBD export of a bookkeeper: " + export.status());
  }

  @Test
  void aBookkeeperAdjustsTheLayoutOfOneDocumentButCannotTurnItIntoACompanyTemplate()
      throws Exception {
    ensureCompany();
    int customer =
        expect(200, post("/api/customers", bookkeeper, tenant, customerJson())).get("id").asInt();
    int draft =
        expect(200, post("/api/invoices", bookkeeper, tenant, invoiceJson(customer, "Lay")))
            .get("id")
            .asInt();
    int own =
        expect(200, post("/api/templates/from-document/" + draft, bookkeeper, tenant, "{}"))
            .get("id")
            .asInt();
    JsonNode stored = expect(200, get("/api/templates/" + own, bookkeeper, tenant));
    assertTrue(stored.get("documentSpecific").asBoolean(), "the copy belongs to the document");

    ObjectNode edit = (ObjectNode) stored.deepCopy();
    edit.put("name", "Mein Layout");
    expect(200, call("PUT", "/api/templates/" + own, bookkeeper, tenant, edit.toString()));
    assertEquals(
        "Mein Layout",
        get("/api/templates/" + own, bookkeeper, tenant).json().get("name").asText());

    // The flags in the body decide nothing: the stored template is document-specific.
    edit.put("documentSpecific", false);
    edit.put("isDefault", true);
    expect(200, call("PUT", "/api/templates/" + own, bookkeeper, tenant, edit.toString()));
    JsonNode after = expect(200, get("/api/templates/" + own, owner, tenant));
    assertTrue(after.get("documentSpecific").asBoolean(), "still the document's own layout");
    assertFalse(after.get("isDefault").asBoolean(), "never a default through the body");

    expect(200, call("DELETE", "/api/templates/" + own, bookkeeper, tenant, null));
    assertEquals(404, get("/api/templates/" + own, owner, tenant).status());
  }

  @Test
  void aBookkeeperLeavesTheCompanyProfileAndTheCompanyTemplatesToTheManagers() throws Exception {
    ensureCompany();
    JsonNode company = companyTemplate();
    int template = company.get("id").asInt();

    refused(post("/api/owners", bookkeeper, tenant, COMPANY), "POST /api/owners");
    refused(
        call(
            "PUT",
            "/api/owners/" + ownerId,
            bookkeeper,
            tenant,
            COMPANY.replace("DE02120300000000202051", "DE89370400440532013000")),
        "PUT /api/owners");
    refused(
        call("DELETE", "/api/owners/" + ownerId, bookkeeper, tenant, null), "DELETE /api/owners");
    assertEquals(
        "DE02120300000000202051",
        get("/api/owners/primary", owner, tenant).json().get("iban").asText(),
        "IBAN unchanged");

    ObjectNode copy = (ObjectNode) company.deepCopy();
    copy.remove("id");
    copy.put("name", "Neue Firmenvorlage");
    refused(post("/api/templates", bookkeeper, tenant, copy.toString()), "POST /api/templates");

    ObjectNode disguised = (ObjectNode) company.deepCopy();
    disguised.put("name", "Umgebaut");
    disguised.put("documentSpecific", true);
    refused(
        call("PUT", "/api/templates/" + template, bookkeeper, tenant, disguised.toString()),
        "PUT of a company template flagged documentSpecific in the body");
    JsonNode unchanged = expect(200, get("/api/templates/" + template, owner, tenant));
    assertFalse(unchanged.get("documentSpecific").asBoolean(), "still a company template");
    assertEquals(company.get("name").asText(), unchanged.get("name").asText());

    refused(
        call("DELETE", "/api/templates/" + template, bookkeeper, tenant, null),
        "DELETE of a company template");
    refused(
        post("/api/templates/" + template + "/set-default", bookkeeper, tenant, null),
        "set-default");
    expect(200, get("/api/templates/" + template, owner, tenant));
  }

  @Test
  void anAdministratorChangesTheCompanyProfileAndTheCompanyTemplates() throws Exception {
    ensureCompany();
    JsonNode company = companyTemplate();
    int template = company.get("id").asInt();
    ObjectNode copy = (ObjectNode) company.deepCopy();
    copy.remove("id");
    copy.put("name", "Admin-Vorlage");
    copy.put("isDefault", false);
    int created =
        expect(200, post("/api/templates", admin, tenant, copy.toString())).get("id").asInt();
    copy.put("id", created);
    copy.put("name", "Admin-Vorlage 2");
    expect(200, call("PUT", "/api/templates/" + created, admin, tenant, copy.toString()));
    expect(200, post("/api/templates/" + created + "/set-default", admin, tenant, null));
    expect(200, post("/api/templates/" + template + "/set-default", admin, tenant, null));
    expect(200, call("DELETE", "/api/templates/" + created, admin, tenant, null));

    int profile = get("/api/owners/primary", admin, tenant).json().get("id").asInt();
    expect(200, call("PUT", "/api/owners/" + profile, admin, tenant, COMPANY));
    expect(200, call("DELETE", "/api/owners/" + profile, admin, tenant, null));
    ownerId = expect(200, post("/api/owners", admin, tenant, COMPANY)).get("id").asInt();
  }

  /**
   * The cleanup of the interactive first steps deletes what they created, the company profile too.
   * It must not be a way around the role: only who manages the profile removes it.
   */
  @Test
  void theTourCleanupDeletesTheCompanyProfileOnlyForAManager() throws Exception {
    String founder = token(idpA, "bk-tour-owner", "bk-tour-owner@example.com");
    int company = signUp(founder, "Tour GmbH");
    String books = token(idpA, "bk-tour-books", "bk-tour-books@example.com");
    member(userId(books), company, "BOOKKEEPER");
    Map<String, String> tour = Map.of("X-Billery-Tour", "1");
    int profile =
        expect(200, call("POST", "/api/owners", founder, company, COMPANY, tour)).get("id").asInt();
    int customer =
        expect(200, call("POST", "/api/customers", books, company, customerJson(), tour))
            .get("id")
            .asInt();

    refused(
        post(
            "/api/tour/cleanup",
            books,
            company,
            "{\"customerId\":" + customer + ",\"ownerId\":" + profile + "}"),
        "cleanup with the company profile");
    assertEquals(
        "DE02120300000000202051",
        get("/api/owners/primary", founder, company).json().path("iban").asText(),
        "the company profile is still there");
    assertEquals(
        200,
        get("/api/customers/" + customer, founder, company).status(),
        "a refused cleanup deletes nothing");

    JsonNode own =
        expect(200, post("/api/tour/cleanup", books, company, "{\"customerId\":" + customer + "}"));
    assertTrue(own.get("customer").asBoolean(), "a bookkeeper removes the practice customer");

    JsonNode managed =
        expect(200, post("/api/tour/cleanup", founder, company, "{\"ownerId\":" + profile + "}"));
    assertTrue(managed.get("owner").asBoolean(), "a manager removes the practice profile");
    assertEquals(0, expect(200, get("/api/owners", founder, company)).size(), "no profile left");
  }

  // ---- helpers ---------------------------------------------------------------------------

  /** A company template of the tenant (a copy of the default templates). */
  private JsonNode companyTemplate() throws Exception {
    for (JsonNode template : get("/api/templates", owner, tenant).json()) {
      if (!template.get("documentSpecific").asBoolean()
          && template.get("documentTypeId").asInt() == 1) {
        return template;
      }
    }
    return fail("no company template of type 1");
  }

  /** The status must be exactly {@code status}; returns the JSON answer. */
  private static JsonNode expect(int status, Reply reply) throws Exception {
    assertEquals(status, reply.status(), reply.body());
    return reply.body().isBlank() ? JSON.getNodeFactory().nullNode() : reply.json();
  }

  /** Refused for the role: 403 with an error code. */
  private static void refused(Reply reply, String what) throws Exception {
    assertEquals(403, reply.status(), what + ": " + reply.body());
    assertFalse(reply.json().path("code").asText().isBlank(), what + ": coded " + reply.body());
  }

  private static String customerJson() {
    return "{\"firstName\":\"Kunde\",\"lastName\":\"K\",\"postalCode\":\"1\",\"city\":\"x\","
        + "\"street\":\"x\",\"houseNumber\":1,\"email\":\"kunde@example.com\"}";
  }

  private static String invoiceJson(int customer, String item) {
    return "{\"customerId\":"
        + customer
        + ",\"invoiceDate\":\"2026-03-01\",\"dueDate\":\"2026-03-31\","
        + "\"workStartDate\":\"2026-03-01\",\"documentTypeId\":1,\"items\":[{"
        + "\"itemType\":\"service\",\"itemName\":\""
        + item
        + "\",\"unit\":\"Stk\","
        + "\"quantity\":1,\"unitPrice\":10,\"taxRate\":19}]}";
  }
}
