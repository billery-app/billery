package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.mail.FakeSmtpServer;
import de.billery.mail.MailProvider;
import de.billery.saas.legal.LegalDocuments;
import de.billery.saas.provisioning.LegalNoticeMailer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The terms and the AV-Vertrag of a SaaS operator (#36), over HTTP against PostgreSQL: a company is
 * only created with the current versions accepted, an existing company is asked again and only its
 * owner accepts, and the owners are told by mail once per version.
 */
class SaasLegalTest extends SaasApiTestBase {

  private static final String CURRENT =
      "{\"name\":\"%s\",\"termsVersion\":\"2027-01\",\"dpaVersion\":\"1.1\"}";

  @Autowired LegalDocuments documents;
  @Autowired MailProvider systemMail;

  @DynamicPropertySource
  static void legal(DynamicPropertyRegistry registry) {
    registry.add("billery.legal.imprint-url", () -> "https://billery.example.com/impressum");
    registry.add("billery.legal.privacy-url", () -> "https://billery.example.com/datenschutz");
    registry.add("billery.legal.terms-url", () -> "https://billery.example.com/agb");
    registry.add("billery.legal.terms-version", () -> "2027-01");
    registry.add("billery.legal.dpa-url", () -> "https://billery.example.com/avv");
    registry.add("billery.legal.dpa-version", () -> "1.1");
    // the operator's system mail account, pointed at the fake SMTP server
    registry.add("mail.host", () -> "127.0.0.1");
    registry.add("mail.port", () -> Integer.toString(smtp.port()));
    registry.add("mail.from", () -> "billery@example.com");
    registry.add("mail.security", () -> "none");
    registry.add("billery.public-url", () -> "https://app.example.com");
  }

  @Test
  void aCompanyIsOnlyCreatedWithTheCurrentVersionsAccepted() throws Exception {
    String ann = token(idpA, "legal-ann", "ann@example.com");
    Reply missing = call("POST", "/api/tenants", ann, null, "{\"name\":\"Ann GmbH\"}");
    assertEquals(400, missing.status());
    assertEquals("saas.legalAcceptanceRequired", missing.json().get("code").asText());
    Reply old =
        call(
            "POST",
            "/api/tenants",
            ann,
            null,
            "{\"name\":\"Ann GmbH\",\"termsVersion\":\"2026-12\",\"dpaVersion\":\"1.1\"}");
    assertEquals(400, old.status(), "an old version is not enough");
    assertEquals(0, count("SELECT count(*) FROM tenant WHERE name = 'Ann GmbH'"));

    Reply created = call("POST", "/api/tenants", ann, null, CURRENT.formatted("Ann GmbH"));
    assertEquals(201, created.status());
    int tenant = created.json().get("tenantId").asInt();
    assertEquals(
        List.of("TENANT_CREATED", "LEGAL_ACCEPTED|terms=2027-01;dpa=1.1"),
        audit(tenant),
        "the acceptance is recorded with the company");

    var state = get("/api/tenant/legal", ann, tenant).json();
    assertTrue(state.get("required").asBoolean());
    assertFalse(state.get("pending").asBoolean());
    assertTrue(state.get("mayAccept").asBoolean());
  }

  @Test
  void anExistingCompanyIsAskedAndOnlyItsOwnerAccepts() throws Exception {
    String owner = token(idpA, "legal-owner", "owner2@example.com");
    String reader = token(idpA, "legal-reader", "reader2@example.com");
    member(userId(owner), 2, "OWNER");
    member(userId(reader), 2, "READER");

    var asReader = get("/api/tenant/legal", reader, 2).json();
    assertTrue(asReader.get("pending").asBoolean(), "never accepted: asked");
    assertFalse(asReader.get("mayAccept").asBoolean());
    assertEquals("https://billery.example.com/agb", asReader.get("termsUrl").asText());
    String accept = "{\"termsVersion\":\"2027-01\",\"dpaVersion\":\"1.1\"}";
    assertEquals(403, call("POST", "/api/tenant/legal/accept", reader, 2, accept).status());
    assertEquals(
        400,
        call(
                "POST",
                "/api/tenant/legal/accept",
                owner,
                2,
                "{\"termsVersion\":\"2026-12\",\"dpaVersion\":\"1.1\"}")
            .status());

    Reply accepted = call("POST", "/api/tenant/legal/accept", owner, 2, accept);
    assertEquals(200, accepted.status());
    assertFalse(accepted.json().get("pending").asBoolean());
    assertEquals(200, call("POST", "/api/tenant/legal/accept", owner, 2, accept).status());
    assertEquals(
        List.of("LEGAL_ACCEPTED|terms=2027-01;dpa=1.1"),
        audit(2),
        "accepting again changes nothing");
    assertFalse(get("/api/tenant/legal", reader, 2).json().get("pending").asBoolean());
  }

  @Test
  void acceptingAtTheSameTimeRecordsOnce() throws Exception {
    admin("INSERT INTO tenant (id, name) VALUES (900, 'Neunhundert')");
    String owner = token(idpA, "legal-four", "vier@example.com");
    member(userId(owner), 900, "OWNER");
    String accept = "{\"termsVersion\":\"2027-01\",\"dpaVersion\":\"1.1\"}";
    var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
    try {
      List<java.util.concurrent.Future<Reply>> replies = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        replies.add(
            pool.submit(() -> call("POST", "/api/tenant/legal/accept", owner, 900, accept)));
      }
      for (var reply : replies) {
        assertEquals(200, reply.get().status());
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(List.of("LEGAL_ACCEPTED|terms=2027-01;dpa=1.1"), audit(900));
  }

  @Test
  void withoutAnOwnerConnectionNobodyIsTold() throws Exception {
    String owner = token(idpA, "legal-none", "keiner@example.com");
    member(userId(owner), 3, "OWNER");
    int before = smtp.received().size();
    assertEquals(0, new LegalNoticeMailer(documents, systemMail, null, "").notifyOwners());
    assertEquals(before, smtp.received().size());
  }

  @Test
  void theOwnersAreToldByMailOncePerVersion() throws Exception {
    String owner = token(idpA, "legal-three", "drei@example.com");
    member(userId(owner), 3, "OWNER");

    // in production the owner of the tables (DB_MIGRATION_USER); here the admin account
    LegalNoticeMailer notices =
        new LegalNoticeMailer(
            documents,
            systemMail,
            new DriverManagerDataSource(ADMIN_URL),
            "https://app.example.com");
    notices.notifyOwners();
    List<FakeSmtpServer.Received> toThree = mailsTo("drei@example.com");
    assertEquals(1, toThree.size());
    assertTrue(toThree.get(0).data().contains("2027-01"), toThree.get(0).data());
    assertEquals(List.of("LEGAL_NOTIFIED|terms=2027-01;dpa=1.1"), audit(3));

    notices.notifyOwners();
    assertEquals(1, mailsTo("drei@example.com").size(), "told once per version");
    assertTrue(
        get("/api/tenant/legal", owner, 3).json().get("pending").asBoolean(),
        "told is not accepted");
  }

  private static List<FakeSmtpServer.Received> mailsTo(String address) {
    List<FakeSmtpServer.Received> mails = new ArrayList<>();
    for (FakeSmtpServer.Received received : smtp.received()) {
      if (received.recipients().stream().anyMatch(r -> r.contains(address))) {
        mails.add(received);
      }
    }
    return mails;
  }

  /** The legal entries of a tenant's administration log, oldest first, as action|details. */
  private static List<String> audit(int tenant) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "SELECT action, details FROM tenant_audit WHERE tenant_id = "
                    + tenant
                    + " AND action IN ('TENANT_CREATED', 'LEGAL_ACCEPTED', 'LEGAL_NOTIFIED')"
                    + " ORDER BY id")) {
      while (rs.next()) {
        String action = rs.getString(1);
        rows.add("TENANT_CREATED".equals(action) ? action : action + "|" + rs.getString(2));
      }
    }
    return rows;
  }

  private static int count(String query) throws SQLException {
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs = statement.executeQuery(query)) {
      rs.next();
      return rs.getInt(1);
    }
  }
}
