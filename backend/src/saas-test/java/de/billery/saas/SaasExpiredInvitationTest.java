package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

/**
 * An expired invitation does not block a new one for the same address: the new one has the role
 * chosen now, a new period of validity, can be accepted and is in the administration log next to
 * the old entries. A valid invitation is still refused, an administrator stays within their role
 * limits, and two simultaneous invitations create only one.
 */
class SaasExpiredInvitationTest extends SaasApiTestBase {

  private static final String INVITE = "{\"email\":\"%s\",\"role\":\"%s\"}";

  /** Lets the open invitation of an address lapse, as if 14 days had passed. */
  static void expire(int tenant, String email) throws SQLException {
    admin(
        "UPDATE tenant_invitation SET created_at = CURRENT_TIMESTAMP - INTERVAL '15 days',"
            + " expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day' WHERE tenant_id = "
            + tenant
            + " AND lower(email) = '"
            + email
            + "' AND accepted_at IS NULL");
  }

  /** The details of the tenant's {@code MEMBER_INVITED} log entries, oldest first. */
  static List<String> invitedEntries(int tenant) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs =
            statement.executeQuery(
                "SELECT details FROM tenant_audit WHERE tenant_id = "
                    + tenant
                    + " AND action = 'MEMBER_INVITED' ORDER BY id")) {
      while (rs.next()) {
        rows.add(rs.getString(1));
      }
    }
    return rows;
  }

  /** The single number a query returns, read as the administrator. */
  static int rows(String sql) throws SQLException {
    try (Connection db = DriverManager.getConnection(ADMIN_URL);
        Statement statement = db.createStatement();
        ResultSet rs = statement.executeQuery(sql)) {
      rs.next();
      return rs.getInt(1);
    }
  }

  private Reply invite(String token, int tenant, String email, String role) throws Exception {
    return post("/api/tenant/invitations", token, tenant, INVITE.formatted(email, role));
  }

  /** Accepts the only invitation of the address and returns the role it got in the tenant. */
  private String acceptAndRole(String owner, int tenant, String subject, String email)
      throws Exception {
    String invitee = token(idpA, subject, email);
    JsonNode pending = get("/api/me", invitee, null).json().get("invitations");
    assertEquals(1, pending.size(), pending.toString());
    Reply accepted =
        post(
            "/api/invitations/" + pending.get(0).get("id").asText() + "/accept",
            invitee,
            null,
            null);
    assertEquals(200, accepted.status(), accepted.body());
    for (JsonNode member : get("/api/tenant/members", owner, tenant).json()) {
      if (email.equals(member.get("email").asText())) {
        return member.get("role").asText();
      }
    }
    return null;
  }

  @Test
  void anExpiredInvitationIsRenewedWithTheSameRoleAndCanBeAccepted() throws Exception {
    String owner = token(idpA, "exp-owner-1", "exp-owner-1@example.com");
    int tenant = signUp(owner, "Ablauf Eins GmbH");
    assertEquals(201, invite(owner, tenant, "renew@example.com", "READER").status());
    expire(tenant, "renew@example.com");
    assertEquals(0, get("/api/tenant/invitations", owner, tenant).json().size());

    Reply again = invite(owner, tenant, "renew@example.com", "READER");
    assertEquals(201, again.status(), again.body());
    assertEquals("READER", again.json().get("role").asText());
    assertEquals(
        1,
        rows(
            "SELECT COUNT(*) FROM tenant_invitation WHERE tenant_id = "
                + tenant
                + " AND email = 'renew@example.com'"
                + " AND expires_at > CURRENT_TIMESTAMP + INTERVAL '13 days'"),
        "a new period of validity");
    JsonNode open = get("/api/tenant/invitations", owner, tenant).json();
    assertEquals(1, open.size(), open.toString());
    assertEquals(
        List.of("renew@example.com (READER)", "renew@example.com (READER)"),
        invitedEntries(tenant),
        "the old entry stays and the new invitation gets one");
    assertEquals("READER", acceptAndRole(owner, tenant, "exp-renew", "renew@example.com"));
  }

  @Test
  void theRenewedInvitationHasTheRoleChosenNow() throws Exception {
    String owner = token(idpA, "exp-owner-2", "exp-owner-2@example.com");
    int tenant = signUp(owner, "Ablauf Zwei GmbH");
    assertEquals(201, invite(owner, tenant, "switch@example.com", "BOOKKEEPER").status());
    expire(tenant, "switch@example.com");

    Reply again = invite(owner, tenant, "switch@example.com", "READER");
    assertEquals(201, again.status(), again.body());
    JsonNode open = get("/api/tenant/invitations", owner, tenant).json();
    assertEquals(1, open.size(), open.toString());
    assertEquals("READER", open.get(0).get("role").asText());
    assertEquals("READER", acceptAndRole(owner, tenant, "exp-switch", "switch@example.com"));
  }

  @Test
  void anAdministratorRenewsOnlyWithinTheirOwnRoleLimits() throws Exception {
    String owner = token(idpA, "exp-owner-3", "exp-owner-3@example.com");
    int tenant = signUp(owner, "Ablauf Drei GmbH");
    String admin = token(idpA, "exp-admin-3", "exp-admin-3@example.com");
    member(userId(admin), tenant, "ADMIN");
    assertEquals(201, invite(owner, tenant, "boss@example.com", "ADMIN").status());
    expire(tenant, "boss@example.com");

    Reply asAdmin = invite(admin, tenant, "boss@example.com", "ADMIN");
    assertEquals(403, asAdmin.status(), "an administrator hands out no ADMIN: " + asAdmin.body());
    Reply asReader = invite(admin, tenant, "boss@example.com", "READER");
    assertEquals(201, asReader.status(), "the expired ADMIN role does not matter: " + asReader);
    assertEquals("READER", asReader.json().get("role").asText());
  }

  @Test
  void twoSimultaneousRenewalsCreateOnlyOneInvitation() throws Exception {
    String owner = token(idpA, "exp-owner-4", "exp-owner-4@example.com");
    int tenant = signUp(owner, "Ablauf Vier GmbH");
    assertEquals(201, invite(owner, tenant, "twice@example.com", "READER").status());
    expire(tenant, "twice@example.com");

    List<CompletableFuture<Integer>> calls = new ArrayList<>();
    for (String role : List.of("READER", "BOOKKEEPER")) {
      calls.add(
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  return invite(owner, tenant, "twice@example.com", role).status();
                } catch (Exception e) {
                  throw new CompletionException(e);
                }
              }));
    }
    List<Integer> statuses = new ArrayList<>(calls.stream().map(CompletableFuture::join).toList());
    statuses.sort(Integer::compare);
    assertEquals(List.of(201, 409), statuses, "one renewal wins, the other is already invited");
    assertEquals(1, get("/api/tenant/invitations", owner, tenant).json().size());
  }

  @Test
  void anExpiredAccountantInvitationFromBeforeTheRoleMigrationDoesNotBlock() throws Exception {
    String owner = token(idpA, "exp-owner-5", "exp-owner-5@example.com");
    int tenant = signUp(owner, "Ablauf Fünf GmbH");
    // #168 renamed only the open ACCOUNTANT invitations; an expired one keeps the old role.
    admin(
        "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by, created_at, expires_at)"
            + " VALUES ("
            + tenant
            + ", 'legacy@example.com', 'ACCOUNTANT', '"
            + userId(owner)
            + "', CURRENT_TIMESTAMP - INTERVAL '30 days', CURRENT_TIMESTAMP - INTERVAL '16 days')");

    Reply again = invite(owner, tenant, "legacy@example.com", "BOOKKEEPER");
    assertEquals(201, again.status(), again.body());
    assertEquals("BOOKKEEPER", again.json().get("role").asText());
  }

  @Test
  void aValidInvitationIsStillRefusedAlsoWithAnotherRole() throws Exception {
    String owner = token(idpA, "exp-owner-6", "exp-owner-6@example.com");
    int tenant = signUp(owner, "Ablauf Sechs GmbH");
    assertEquals(201, invite(owner, tenant, "valid@example.com", "READER").status());

    Reply again = invite(owner, tenant, "valid@example.com", "BOOKKEEPER");
    assertEquals(409, again.status(), again.body());
    assertEquals("saas.inviteAlreadyInvited", again.json().get("code").asText());
    JsonNode open = get("/api/tenant/invitations", owner, tenant).json();
    assertEquals(1, open.size(), open.toString());
    assertEquals("READER", open.get(0).get("role").asText());
  }
}
