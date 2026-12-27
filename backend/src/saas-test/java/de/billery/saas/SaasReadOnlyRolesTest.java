package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * The roles that only read (#168) and what each role sees, with real data: the tax adviser ({@code
 * ACCOUNTANT}) downloads the GoBD export and changes nothing, a reader does not export the company,
 * a tax adviser may still leave, and only owners and administrators see the SMTP details of the
 * mail accounts.
 */
class SaasReadOnlyRolesTest extends SaasApiTestBase {

  private static final String GOBD =
      "/api/export/gobd?from=2026-01-01&to=2026-12-31&documents=false";

  private static int tenant;

  /** The members by role code, in the order of the role table. */
  private static final Map<String, String> TOKENS = new LinkedHashMap<>();

  private static int customer;
  private static int invoice;

  /** One company with a member of each of the five roles and a little data (once per class). */
  private void ensureCompany() throws Exception {
    if (TOKENS.size() == 5) {
      return;
    }
    TOKENS.clear();
    String owner = token(idpA, "ro-owner", "ro-owner@example.com");
    int company = signUp(owner, "Nur-Lesen GmbH");
    TOKENS.put("OWNER", owner);
    for (String role : new String[] {"ADMIN", "BOOKKEEPER", "ACCOUNTANT", "READER"}) {
      String name = "ro-" + role.toLowerCase(java.util.Locale.ROOT);
      String token = token(idpA, name, name + "@example.com");
      String id = userId(token);
      assertDoesNotThrow(() -> member(id, company, role), "the database accepts " + role);
      TOKENS.put(role, token);
    }
    tenant = company;
    Reply created =
        post(
            "/api/customers",
            owner,
            tenant,
            "{\"firstName\":\"Kunde\",\"lastName\":\"K\",\"postalCode\":\"1\",\"city\":\"x\","
                + "\"street\":\"x\",\"houseNumber\":1}");
    assertEquals(200, created.status(), created.body());
    customer = created.json().get("id").asInt();
    Reply draft =
        post(
            "/api/invoices",
            owner,
            tenant,
            "{\"customerId\":"
                + customer
                + ",\"invoiceDate\":\"2026-03-01\",\"dueDate\":\"2026-03-31\",\"documentTypeId\":1,"
                + "\"items\":[{\"itemType\":\"service\",\"itemName\":\"Pos\",\"unit\":\"Stk\","
                + "\"quantity\":1,\"unitPrice\":10,\"taxRate\":19}]}");
    assertEquals(200, draft.status(), draft.body());
    invoice = draft.json().get("id").asInt();
    Reply account =
        post(
            "/api/mail/accounts",
            owner,
            tenant,
            "{\"name\":\"Konto\",\"host\":\"smtp.example.com\",\"port\":587,"
                + "\"security\":\"STARTTLS\",\"username\":\"rechnung\",\"password\":\"Geheim-1\","
                + "\"fromAddress\":\"rechnung@example.com\",\"fromName\":\"Firma\"}");
    assertEquals(201, account.status(), account.body());
  }

  @Test
  void everyRoleButTheReaderDownloadsTheGobdExport() throws Exception {
    ensureCompany();
    for (String role : new String[] {"OWNER", "ADMIN", "BOOKKEEPER", "ACCOUNTANT"}) {
      Reply export = get(GOBD, TOKENS.get(role), tenant);
      // Only status and code in the message: the answer of an allowed export is a ZIP.
      assertEquals(200, export.status(), role + " GoBD export: " + export.status());
    }
    Reply refused = get(GOBD, TOKENS.get("READER"), tenant);
    assertEquals(403, refused.status(), "a reader exports no company data: " + refused.status());
    String code = refused.json().path("code").asText();
    assertFalse(code.isBlank(), "a coded refusal, status " + refused.status());
    assertNotEquals("saas.roleReadOnly", code, "a GET is refused by its own code");
  }

  @Test
  void aTaxAdviserReadsEverythingAndChangesNothing() throws Exception {
    ensureCompany();
    String adviser = TOKENS.get("ACCOUNTANT");
    assertEquals(200, get("/api/customers/page", adviser, tenant).status());
    assertEquals(200, get("/api/invoices/" + invoice, adviser, tenant).status());
    assertEquals(200, get("/api/templates", adviser, tenant).status());

    Map<String, Reply> writes = new LinkedHashMap<>();
    writes.put(
        "POST /api/customers",
        post("/api/customers", adviser, tenant, "{\"firstName\":\"x\",\"lastName\":\"y\"}"));
    writes.put(
        "PUT /api/invoices/{id}",
        call(
            "PUT",
            "/api/invoices/" + invoice,
            adviser,
            tenant,
            "{\"customerId\":"
                + customer
                + ",\"invoiceDate\":\"2026-03-01\",\"documentTypeId\":1,\"items\":[]}"));
    writes.put(
        "PATCH /api/invoices/{id}/status",
        call(
            "PATCH",
            "/api/invoices/" + invoice + "/status",
            adviser,
            tenant,
            "{\"documentStatusId\":2}"));
    writes.put(
        "DELETE /api/customers/{id}",
        call("DELETE", "/api/customers/" + customer, adviser, tenant, null));
    writes.put(
        "POST /api/recurring-plans",
        post(
            "/api/recurring-plans",
            adviser,
            tenant,
            "{\"sourceInvoiceId\":"
                + invoice
                + ",\"intervalMonths\":1,\"startDate\":\"2027-01-01\"}"));
    writes.put("POST /api/upload", upload(adviser, tenant, PNG));
    for (Map.Entry<String, Reply> write : writes.entrySet()) {
      Reply reply = write.getValue();
      assertEquals(403, reply.status(), write.getKey() + ": " + reply.body());
      assertEquals(
          "saas.roleReadOnly", reply.json().path("code").asText(), write.getKey() + " code");
    }
    assertEquals(200, get("/api/customers/" + customer, adviser, tenant).status(), "not deleted");
  }

  @Test
  void aTaxAdviserMayLeaveTheCompany() throws Exception {
    ensureCompany();
    String adviser = TOKENS.get("ACCOUNTANT");
    String ownId = userId(adviser);
    Reply left = call("DELETE", "/api/tenant/members/" + ownId, adviser, tenant, null);
    assertEquals(200, left.status(), left.body());
    assertEquals(403, get("/api/customers/page", adviser, tenant).status(), "no longer a member");
    // put the member back for the other tests of this class
    member(ownId, tenant, "ACCOUNTANT");
  }

  @Test
  void onlyOwnersAndAdministratorsSeeTheSmtpDetailsOfTheMailAccounts() throws Exception {
    ensureCompany();
    Set<String> reduced = Set.of("id", "name", "fromAddress", "isDefault");
    for (Map.Entry<String, String> member : TOKENS.entrySet()) {
      Reply list = get("/api/mail/accounts", member.getValue(), tenant);
      assertEquals(200, list.status(), member.getKey() + ": " + list.body());
      JsonNode accounts = list.json();
      assertEquals(1, accounts.size(), member.getKey() + ": " + list.body());
      Set<String> fields = new TreeSet<>();
      accounts.get(0).fieldNames().forEachRemaining(fields::add);
      boolean manager = "OWNER".equals(member.getKey()) || "ADMIN".equals(member.getKey());
      if (manager) {
        assertTrue(
            fields.containsAll(Set.of("host", "port", "username", "security", "hasPassword")),
            member.getKey() + " sees the full view: " + fields);
        assertEquals("smtp.example.com", accounts.get(0).get("host").asText());
      } else {
        assertEquals(new TreeSet<>(reduced), fields, member.getKey() + " sees only " + reduced);
        assertFalse(list.body().contains("smtp.example.com"), member.getKey() + ": " + list.body());
      }
    }
  }
}
