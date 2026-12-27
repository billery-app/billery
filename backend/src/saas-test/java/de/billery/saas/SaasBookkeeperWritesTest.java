package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Every endpoint of the {@code WRITE} group of {@link SaasRoleMatrixTest}, called by a bookkeeper
 * ({@code BOOKKEEPER}, #168) with valid data: each one answers with its concrete success status.
 * The matrix only proves that a role is not refused (placeholder ids, 400 / 404 count as allowed);
 * this table proves that the request really works for the bookkeeper. A {@code WRITE} endpoint
 * without a row here fails {@link #theTableCoversEveryWriteEndpoint()}.
 *
 * <p>The data is created by the owner; the rows run in the order of the table, so that a row that
 * removes something (a draft, an unbilled item, a plan) uses an object no later row needs.
 */
class SaasBookkeeperWritesTest extends SaasApiTestBase {

  /** A request of the bookkeeper and the status it must get. */
  private record Row(int status, Step step) {}

  @FunctionalInterface
  private interface Step {
    Reply run(Data d) throws Exception;
  }

  /** The ids the rows work on, created by the owner; requests through it act as the bookkeeper. */
  private final class Data {
    String owner;
    String bookkeeper;
    int tenant;
    int customer;
    int spareCustomer;
    int article;
    int spareArticle;
    int service;
    int spareService;
    int equipment;
    int spareEquipment;
    int draft;
    int draftToIssue;
    int draftToDelete;
    int draftForLayout;
    int layoutTemplate;
    int companyTemplate;
    int issued;
    int issuedToCancel;
    int issuedToPayInFull;
    int payment;
    int acceptedOffer;
    int offerToRevise;
    int billingOffer;
    String revision;
    int snippet;
    int servicePackage;
    int unbilled;
    int timer;
    int plan;
    int mailAccount;

    Reply call(String method, String path, String body) throws Exception {
      return SaasBookkeeperWritesTest.this.call(method, path, bookkeeper, tenant, body);
    }

    Reply importDocx() throws Exception {
      return importDocument(bookkeeper, tenant);
    }

    Reply uploadPng() throws Exception {
      return upload(bookkeeper, tenant, PNG);
    }
  }

  private static Map<String, Row> table() {
    Map<String, Row> t = new LinkedHashMap<>();
    // catalogue
    t.put("POST /api/articles", new Row(200, d -> post("/api/articles", d, article("Neu"))));
    t.put(
        "PUT /api/articles/{id}",
        new Row(200, d -> put("/api/articles/" + d.article, d, article("Geändert"))));
    t.put(
        "DELETE /api/articles/{id}",
        new Row(200, d -> delete("/api/articles/" + d.spareArticle, d)));
    t.put("POST /api/services", new Row(200, d -> post("/api/services", d, service("Neu"))));
    t.put(
        "PUT /api/services/{id}",
        new Row(200, d -> put("/api/services/" + d.service, d, service("Geändert"))));
    t.put(
        "DELETE /api/services/{id}",
        new Row(200, d -> delete("/api/services/" + d.spareService, d)));
    t.put("POST /api/equipment", new Row(200, d -> post("/api/equipment", d, equipment("Neu"))));
    t.put(
        "PUT /api/equipment/{id}",
        new Row(200, d -> put("/api/equipment/" + d.equipment, d, equipment("Geändert"))));
    t.put(
        "DELETE /api/equipment/{id}",
        new Row(200, d -> delete("/api/equipment/" + d.spareEquipment, d)));
    t.put(
        "POST /api/service-packages",
        new Row(200, d -> post("/api/service-packages", d, servicePackage("Neu", d.article))));
    t.put(
        "PUT /api/service-packages/{id}",
        new Row(
            200,
            d ->
                put(
                    "/api/service-packages/" + d.servicePackage,
                    d,
                    servicePackage("Geändert", d.article))));
    t.put(
        "DELETE /api/service-packages/{id}",
        new Row(200, d -> delete("/api/service-packages/" + d.servicePackage, d)));
    t.put(
        "POST /api/catalog/price-adjustment",
        new Row(
            200,
            d ->
                post(
                    "/api/catalog/price-adjustment",
                    d,
                    "{\"articleIds\":[" + d.article + "],\"percent\":3,\"apply\":false}")));
    t.put("POST /api/snippets", new Row(200, d -> post("/api/snippets", d, snippet("Neu"))));
    t.put(
        "PUT /api/snippets/{id}",
        new Row(200, d -> put("/api/snippets/" + d.snippet, d, snippet("Geändert"))));
    t.put("DELETE /api/snippets/{id}", new Row(200, d -> delete("/api/snippets/" + d.snippet, d)));
    // customers
    t.put("POST /api/customers", new Row(200, d -> post("/api/customers", d, customer("Neu"))));
    t.put(
        "PUT /api/customers/{id}",
        new Row(200, d -> put("/api/customers/" + d.customer, d, customer("Geändert"))));
    t.put(
        "DELETE /api/customers/{id}",
        new Row(200, d -> delete("/api/customers/" + d.spareCustomer, d)));
    // unbilled work and the timer
    t.put(
        "POST /api/unbilled",
        new Row(
            200,
            d ->
                post(
                    "/api/unbilled",
                    d,
                    "{\"customerId\":" + d.customer + ",\"itemName\":\"Arbeit\",\"quantity\":1}")));
    t.put(
        "PUT /api/unbilled/{id}",
        new Row(
            200,
            d -> put("/api/unbilled/" + d.unbilled, d, "{\"itemName\":\"Mehr\",\"quantity\":2}")));
    t.put("DELETE /api/unbilled/{id}", new Row(204, d -> delete("/api/unbilled/" + d.unbilled, d)));
    t.put(
        "POST /api/unbilled/timer",
        new Row(
            200,
            d ->
                post(
                    "/api/unbilled/timer",
                    d,
                    "{\"customerId\":" + d.customer + ",\"serviceId\":" + d.service + "}")));
    t.put(
        "POST /api/unbilled/{id}/stop",
        new Row(200, d -> post("/api/unbilled/" + d.timer + "/stop", d, null)));
    // documents
    t.put(
        "POST /api/invoices",
        new Row(200, d -> post("/api/invoices", d, invoice(d.customer, "Neu"))));
    t.put(
        "PUT /api/invoices/{id}",
        new Row(200, d -> put("/api/invoices/" + d.draft, d, invoice(d.customer, "Geändert"))));
    t.put(
        "PATCH /api/invoices/{id}/status",
        new Row(
            200,
            d ->
                d.call(
                    "PATCH",
                    "/api/invoices/" + d.draftToIssue + "/status",
                    "{\"documentStatusId\":2}")));
    t.put(
        "POST /api/invoices/{id}/clone",
        new Row(200, d -> post("/api/invoices/" + d.draft + "/clone", d, "{}")));
    t.put(
        "POST /api/invoices/{id}/archive",
        new Row(200, d -> post("/api/invoices/" + d.draft + "/archive", d, null)));
    t.put(
        "POST /api/invoices/{id}/unarchive",
        new Row(200, d -> post("/api/invoices/" + d.draft + "/unarchive", d, null)));
    t.put(
        "DELETE /api/invoices/{id}",
        new Row(200, d -> delete("/api/invoices/" + d.draftToDelete, d)));
    t.put(
        "POST /api/invoices/{id}/cancel",
        new Row(200, d -> post("/api/invoices/" + d.issuedToCancel + "/cancel", d, "{}")));
    t.put(
        "POST /api/invoices/{id}/convert",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.acceptedOffer + "/convert",
                    d,
                    "{\"invoiceDate\":\"2026-12-13\"}")));
    t.put(
        "POST /api/invoices/{id}/revise",
        new Row(
            200,
            d -> post("/api/invoices/" + d.offerToRevise + "/revise", d, offer(d.customer, 2))));
    t.put(
        "POST /api/invoices/{id}/billing",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.billingOffer + "/billing",
                    d,
                    "{\"requestId\":\"7a1c2e4b-52e1-4aeb-9229-1c96c140256a\",\"kind\":\"ADVANCE\","
                        + "\"amount\":10,\"invoiceDate\":\"2026-03-01\","
                        + "\"workStartDate\":\"2026-03-01\",\"revision\":\""
                        + d.revision
                        + "\"}")));
    t.put(
        "POST /api/invoices/{id}/payments",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.issued + "/payments",
                    d,
                    "{\"paymentDate\":\"2026-03-06\",\"amount\":1.00,\"paymentMethod\":\"Bank\","
                        + "\"reference\":\"Teil\",\"notes\":\"\"}")));
    t.put(
        "POST /api/invoices/{id}/payments/{paymentId}/reverse",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.issued + "/payments/" + d.payment + "/reverse", d, "{}")));
    t.put(
        "POST /api/invoices/{id}/payments/full",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.issuedToPayInFull + "/payments/full",
                    d,
                    "{\"paymentDate\":\"2026-03-06\"}")));
    t.put(
        "POST /api/invoices/{id}/dunnings",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.issued + "/dunnings",
                    d,
                    "{\"stage\":0,\"dueDate\":\"2099-01-01\",\"text\":\"Bitte zahlen\"}")));
    t.put(
        "POST /api/invoices/{id}/mail",
        new Row(
            200,
            d ->
                post(
                    "/api/invoices/" + d.issued + "/mail",
                    d,
                    "{\"accountId\":"
                        + d.mailAccount
                        + ",\"to\":[\"kunde@example.com\"],\"subject\":\"Rechnung\","
                        + "\"text\":\"Anbei\"}")));
    t.put("POST /api/documents/import", new Row(200, d -> d.importDocx()));
    // recurring invoices
    t.put(
        "POST /api/recurring-plans",
        new Row(200, d -> post("/api/recurring-plans", d, plan(d.issued))));
    t.put(
        "PUT /api/recurring-plans/{id}",
        new Row(
            200,
            d ->
                put(
                    "/api/recurring-plans/" + d.plan,
                    d,
                    "{\"intervalMonths\":3,\"active\":false}")));
    t.put(
        "POST /api/recurring-plans/seen",
        new Row(204, d -> post("/api/recurring-plans/seen", d, null)));
    t.put(
        "DELETE /api/recurring-plans/{id}",
        new Row(204, d -> delete("/api/recurring-plans/" + d.plan, d)));
    // the layout of one document, previews and exports
    t.put(
        "POST /api/templates/from-document/{documentId}",
        new Row(200, d -> post("/api/templates/from-document/" + d.draft, d, "{}")));
    t.put(
        "PUT /api/templates/{id}",
        new Row(
            200,
            d -> {
              ObjectNode edit =
                  (ObjectNode)
                      d.call("GET", "/api/templates/" + d.layoutTemplate, null).json().deepCopy();
              edit.put("name", "Mein Layout");
              return put("/api/templates/" + d.layoutTemplate, d, edit.toString());
            }));
    t.put(
        "DELETE /api/templates/{id}",
        new Row(200, d -> delete("/api/templates/" + d.layoutTemplate, d)));
    t.put(
        "POST /api/templates/preview",
        new Row(
            200,
            d ->
                post(
                    "/api/templates/preview",
                    d,
                    "{\"templateData\":{\"name\":\"Vorschau\",\"documentTypeId\":1,\"blocks\":"
                        + JSON.writeValueAsString(
                            "[{\"id\":\"h\",\"type\":\"header\",\"order\":0,"
                                + "\"data\":{\"companyName\":\"Vorschau\"},\"config\":{}}]")
                        + "}}")));
    t.put(
        "POST /api/templates/{id}/export",
        new Row(
            200,
            d ->
                post(
                    "/api/templates/" + d.companyTemplate + "/export",
                    d,
                    "{\"format\":\"docx\",\"textFields\":{}}")));
    t.put("POST /api/upload", new Row(200, d -> d.uploadPng()));
    t.put("POST /api/tour/cleanup", new Row(200, d -> post("/api/tour/cleanup", d, "{}")));
    return t;
  }

  @Test
  void theTableCoversEveryWriteEndpoint() {
    TreeSet<String> missing = new TreeSet<>(SaasRoleMatrixTest.WRITE);
    missing.removeAll(table().keySet());
    TreeSet<String> stale = new TreeSet<>(table().keySet());
    stale.removeAll(SaasRoleMatrixTest.WRITE);
    assertTrue(
        missing.isEmpty(),
        "WRITE endpoints without a bookkeeper row here:\n" + String.join("\n", missing));
    assertTrue(stale.isEmpty(), "rows that are not in WRITE:\n" + String.join("\n", stale));
  }

  @Test
  void aBookkeeperSucceedsOnEveryWriteEndpointWithValidData() throws Exception {
    Data d = data();
    List<String> problems = new ArrayList<>();
    for (Map.Entry<String, Row> row : table().entrySet()) {
      Reply reply = row.getValue().step().run(d);
      if (reply.status() != row.getValue().status()) {
        // Only status and code: some answers are files (PDF, DOCX).
        problems.add(
            row.getKey()
                + ": expected "
                + row.getValue().status()
                + " but got "
                + reply.status()
                + " "
                + code(reply));
      }
    }
    assertTrue(problems.isEmpty(), String.join("\n", problems));
  }

  // ---- the data --------------------------------------------------------------------------

  private Data data() throws Exception {
    Data d = new Data();
    d.owner = token(idpA, "bkw-owner", "bkw-owner@example.com");
    d.tenant = signUp(d.owner, "Schreibtabelle GmbH");
    d.bookkeeper = token(idpA, "bkw-books", "bkw-books@example.com");
    String bookkeeperId = userId(d.bookkeeper);
    int tenant = d.tenant;
    assertDoesNotThrow(
        () -> member(bookkeeperId, tenant, "BOOKKEEPER"), "the database accepts BOOKKEEPER");
    ownerCreates(
        d,
        "/api/owners",
        "{\"firstName\":\"O\",\"lastName\":\"W\",\"companyName\":\"Schreibtabelle GmbH\","
            + "\"companyType\":\"GmbH\",\"postalCode\":\"12345\",\"city\":\"Berlin\","
            + "\"street\":\"Weg\",\"houseNumber\":1,\"email\":\"o@x.de\","
            + "\"taxId\":\"DE123456789\",\"iban\":\"DE02120300000000202051\","
            + "\"isSmallBusiness\":false}");
    d.customer = ownerCreates(d, "/api/customers", customer("Kunde"));
    d.spareCustomer = ownerCreates(d, "/api/customers", customer("Ohne Belege"));
    d.article = ownerCreates(d, "/api/articles", article("Artikel"));
    d.spareArticle = ownerCreates(d, "/api/articles", article("Übrig"));
    d.equipment = ownerCreates(d, "/api/equipment", equipment("Gerät"));
    d.spareEquipment = ownerCreates(d, "/api/equipment", equipment("Übrig"));
    d.service = ownerCreates(d, "/api/services", service("Leistung"));
    d.spareService = ownerCreates(d, "/api/services", service("Übrig"));
    d.draft = ownerCreates(d, "/api/invoices", invoice(d.customer, "Entwurf"));
    d.draftToIssue = ownerCreates(d, "/api/invoices", invoice(d.customer, "Ausstellen"));
    d.draftToDelete = ownerCreates(d, "/api/invoices", invoice(d.customer, "Löschen"));
    d.draftForLayout = ownerCreates(d, "/api/invoices", invoice(d.customer, "Layout"));
    d.layoutTemplate = ownerCreates(d, "/api/templates/from-document/" + d.draftForLayout, "{}");
    d.companyTemplate = companyTemplate(d);
    d.issued = issued(d, "Offen");
    d.issuedToCancel = issued(d, "Storno");
    d.issuedToPayInFull = issued(d, "Voll");
    d.payment =
        ownerCreates(
            d,
            "/api/invoices/" + d.issued + "/payments",
            "{\"paymentDate\":\"2026-03-05\",\"amount\":2.00,\"paymentMethod\":\"Bank\","
                + "\"reference\":\"Anzahlung\",\"notes\":\"\"}");
    d.acceptedOffer = acceptedOffer(d);
    d.offerToRevise = acceptedOffer(d);
    d.billingOffer = acceptedOffer(d);
    d.revision =
        ownerReads(d, "/api/invoices/" + d.billingOffer + "/billing").get("revision").asText();
    d.snippet = ownerCreates(d, "/api/snippets", snippet("Gruß"));
    d.servicePackage = ownerCreates(d, "/api/service-packages", servicePackage("Paket", d.article));
    d.unbilled =
        ownerCreates(
            d,
            "/api/unbilled",
            "{\"customerId\":" + d.customer + ",\"itemName\":\"Offen\",\"quantity\":2}");
    d.timer =
        ownerCreates(
            d, "/api/unbilled/timer", "{\"customerId\":" + d.customer + ",\"name\":\"Uhr\"}");
    d.plan = ownerCreates(d, "/api/recurring-plans", plan(d.issued));
    d.mailAccount =
        ownerCreates(
            d,
            "/api/mail/accounts",
            "{\"name\":\"Konto\",\"host\":\"127.0.0.1\",\"port\":"
                + smtp.port()
                + ",\"security\":\"NONE\",\"fromAddress\":\"rechnung@example.com\"}");
    return d;
  }

  private int ownerCreates(Data d, String path, String body) throws Exception {
    Reply reply = post(path, d.owner, d.tenant, body);
    assertTrue(reply.status() / 100 == 2, path + " -> " + reply.status() + " " + reply.body());
    return reply.json().get("id").asInt();
  }

  private JsonNode ownerReads(Data d, String path) throws Exception {
    Reply reply = get(path, d.owner, d.tenant);
    assertEquals(200, reply.status(), path + ": " + reply.body());
    return reply.json();
  }

  private int issued(Data d, String item) throws Exception {
    int id = ownerCreates(d, "/api/invoices", invoice(d.customer, item));
    Reply issued =
        call(
            "PATCH",
            "/api/invoices/" + id + "/status",
            d.owner,
            d.tenant,
            "{\"documentStatusId\":2}");
    assertEquals(200, issued.status(), issued.body());
    return id;
  }

  private int acceptedOffer(Data d) throws Exception {
    int id = ownerCreates(d, "/api/invoices", offer(d.customer, 1));
    Reply accepted =
        call(
            "PATCH",
            "/api/invoices/" + id + "/status",
            d.owner,
            d.tenant,
            "{\"documentStatusId\":3}");
    assertEquals(200, accepted.status(), accepted.body());
    return id;
  }

  private int companyTemplate(Data d) throws Exception {
    for (JsonNode template : ownerReads(d, "/api/templates")) {
      if (!template.get("documentSpecific").asBoolean()
          && template.get("documentTypeId").asInt() == 1) {
        return template.get("id").asInt();
      }
    }
    return fail("no company template of type 1");
  }

  // ---- requests of the bookkeeper --------------------------------------------------------

  private static Reply post(String path, Data d, String body) throws Exception {
    return d.call("POST", path, body);
  }

  private static Reply put(String path, Data d, String body) throws Exception {
    return d.call("PUT", path, body);
  }

  private static Reply delete(String path, Data d) throws Exception {
    return d.call("DELETE", path, null);
  }

  /** The error code of a JSON error answer, "-" for any other answer. */
  private static String code(Reply reply) {
    try {
      JsonNode json = reply.json();
      return json.isObject() && json.hasNonNull("code") ? json.get("code").asText() : "-";
    } catch (java.io.IOException | RuntimeException e) {
      return "-";
    }
  }

  // ---- bodies ----------------------------------------------------------------------------

  private static String article(String name) {
    return "{\"name\":\""
        + name
        + "\",\"description\":\"d\",\"unit\":\"Stk\",\"purchasePrice\":1,\"salesPrice\":10,"
        + "\"taxRate\":19}";
  }

  private static String service(String name) {
    return "{\"name\":\""
        + name
        + "\",\"description\":\"d\",\"hourlyRate\":50,\"unit\":\"h\",\"taxRate\":19}";
  }

  private static String equipment(String name) {
    return "{\"name\":\"" + name + "\",\"purchaseValue\":1000,\"status\":\"active\"}";
  }

  private static String servicePackage(String name, int article) {
    return "{\"name\":\""
        + name
        + "\",\"lines\":[{\"itemType\":\"article\",\"itemId\":"
        + article
        + ",\"quantity\":2}]}";
  }

  private static String snippet(String name) {
    return "{\"name\":\"" + name + "\",\"text\":\"Hallo {{kunde}}\",\"mail\":true}";
  }

  private static String customer(String name) {
    return "{\"firstName\":\""
        + name
        + "\",\"lastName\":\"K\",\"postalCode\":\"10115\",\"city\":\"Berlin\","
        + "\"street\":\"Str\",\"houseNumber\":2,\"email\":\"kunde@example.com\"}";
  }

  private static String invoice(int customer, String item) {
    return "{\"customerId\":"
        + customer
        + ",\"invoiceDate\":\"2026-03-01\",\"dueDate\":\"2026-03-31\","
        + "\"workStartDate\":\"2026-03-01\",\"documentTypeId\":1,\"items\":[{"
        + "\"itemType\":\"service\",\"itemName\":\""
        + item
        + "\",\"unit\":\"Stk\",\"quantity\":1,\"unitPrice\":10,\"taxRate\":19}]}";
  }

  private static String offer(int customer, int quantity) {
    return "{\"customerId\":"
        + customer
        + ",\"invoiceDate\":\"2026-03-01\",\"documentTypeId\":2,\"items\":[{\"itemType\":"
        + "\"service\",\"itemName\":\"Montage\",\"quantity\":"
        + quantity
        + ",\"unitPrice\":100,\"taxRate\":19}]}";
  }

  private static String plan(int invoice) {
    return "{\"sourceInvoiceId\":"
        + invoice
        + ",\"intervalMonths\":1,\"startDate\":\"2099-01-01\"}";
  }
}
