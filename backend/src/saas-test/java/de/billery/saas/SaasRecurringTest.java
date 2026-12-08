package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import de.billery.saas.recurring.SaasRecurringInvoiceJob;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Recurring invoices in SaaS (#71), against PostgreSQL as the application role: the job learns the
 * companies with due plans from {@code recurring_due_tenants} and creates the drafts in each one's
 * own context; another company and a closed one get nothing.
 */
class SaasRecurringTest extends SaasApiTestBase {

  @Autowired SaasRecurringInvoiceJob job;

  @Test
  void theJobCreatesTheDueDraftsOfEachCompanyInItsOwnContext() throws Exception {
    String owner = token(idpA, "rec-owner", "rec@example.com");
    int due = company(owner, "Serie fällig GmbH");
    int later = company(owner, "Serie später GmbH");
    int closed = company(owner, "Serie geschlossen GmbH");
    plan(owner, due, "2027-01-01");
    plan(owner, later, "2099-01-01");
    plan(owner, closed, "2027-01-01");
    assertEquals(200, post("/api/tenant/close", owner, closed, null).status());

    assertEquals(3, job.run(LocalDate.of(2027, 3, 15)), "January to March of the due company");

    assertEquals(4, invoices(owner, due), "the source and three drafts");
    assertEquals(1, invoices(owner, later));
    assertEquals(1, invoices(owner, closed), "a closed company is read-only");
    JsonNode plans = get("/api/recurring-plans", owner, due).json();
    assertEquals(3, plans.get(0).get("unseenDrafts").asInt());
    assertEquals("2027-04-01", plans.get(0).get("nextDate").asText());
    assertEquals(0, job.run(LocalDate.of(2027, 3, 15)), "nothing twice");
  }

  private int company(String token, String name) throws Exception {
    Reply reply = call("POST", "/api/tenants", token, null, "{\"name\":\"" + name + "\"}");
    assertEquals(201, reply.status(), reply.body());
    int tenant = reply.json().get("tenantId").asInt();
    assertEquals(
        200,
        call(
                "POST",
                "/api/owners",
                token,
                tenant,
                "{\"firstName\":\"Ina\",\"lastName\":\"Serie\",\"companyName\":\"" + name + "\"}")
            .status());
    return tenant;
  }

  /** An invoice draft with one line and a monthly plan of it. */
  private void plan(String token, int tenant, String start) throws Exception {
    Reply customer =
        call(
            "POST",
            "/api/customers",
            token,
            tenant,
            "{\"firstName\":\"Kunde\",\"lastName\":\"Abo\",\"postalCode\":\"1\","
                + "\"city\":\"O\",\"street\":\"W\",\"houseNumber\":1}");
    assertEquals(200, customer.status(), customer.body());
    Reply invoice =
        call(
            "POST",
            "/api/invoices",
            token,
            tenant,
            "{\"customerId\":"
                + customer.json().get("id").asInt()
                + ",\"invoiceDate\":\"2026-12-01\",\"documentTypeId\":1,\"items\":["
                + "{\"itemType\":\"CUSTOM\",\"itemName\":\"Wartung {{leistungszeitraum}}\","
                + "\"unit\":\"Stk\",\"quantity\":1,\"unitPrice\":50,\"taxRate\":19}]}");
    assertEquals(200, invoice.status(), invoice.body());
    Reply plan =
        call(
            "POST",
            "/api/recurring-plans",
            token,
            tenant,
            "{\"sourceInvoiceId\":"
                + invoice.json().get("id").asInt()
                + ",\"intervalMonths\":1,\"startDate\":\""
                + start
                + "\"}");
    assertEquals(200, plan.status(), plan.body());
  }

  private int invoices(String token, int tenant) throws Exception {
    JsonNode page = get("/api/invoices/page?page=0&size=50", token, tenant).json();
    assertTrue(page.has("total"), page.toString());
    return page.get("total").asInt();
  }
}
