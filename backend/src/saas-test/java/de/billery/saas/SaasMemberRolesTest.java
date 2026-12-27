package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

/**
 * Changing and removing <b>existing</b> members with the five roles (#168): an owner manages every
 * role, an administrator only bookkeepers, tax advisers and readers, both for the member's current
 * role and for the new one ({@code Permissions.mayManage}); the other roles manage nobody, and
 * every member may leave. Inviting is covered by {@code SaasApiTest}.
 */
class SaasMemberRolesTest extends SaasApiTestBase {

  private String owner;
  private int tenant;

  /** A signed-in user who is a member of the tenant with {@code role}; returns their token. */
  private String memberAs(String name, String role) throws Exception {
    String token = token(idpA, "mr-" + name, "mr-" + name + "@example.com");
    String id = userId(token);
    assertDoesNotThrow(
        () -> member(id, tenant, role), "the database accepts the role " + role + " for " + name);
    return token;
  }

  private void company(String name) throws Exception {
    owner = token(idpA, "mr-owner-" + name, "mr-owner-" + name + "@example.com");
    tenant = signUp(owner, "Rollen " + name);
  }

  /** The member's role as the owner's member list shows it, null when no longer a member. */
  private String roleOf(String token) throws Exception {
    String id = userId(token);
    for (JsonNode member : get("/api/tenant/members", owner, tenant).json()) {
      if (id.equals(member.get("userId").asText())) {
        return member.get("role").asText();
      }
    }
    return null;
  }

  private Reply change(String actor, String member, String role) throws Exception {
    return call(
        "PUT",
        "/api/tenant/members/" + userId(member),
        actor,
        tenant,
        "{\"role\":\"" + role + "\"}");
  }

  private Reply remove(String actor, String member) throws Exception {
    return call("DELETE", "/api/tenant/members/" + userId(member), actor, tenant, null);
  }

  private static void notManageable(Reply reply, String what) throws Exception {
    assertEquals(403, reply.status(), what + ": " + reply.body());
    assertEquals("saas.roleNotManageable", reply.json().get("code").asText(), what);
  }

  @Test
  void anAdministratorChangesExistingBookkeepersTaxAdvisersAndReaders() throws Exception {
    company("a");
    String admin = memberAs("a-admin", "ADMIN");
    String books = memberAs("a-books", "BOOKKEEPER");
    String adviser = memberAs("a-adviser", "ACCOUNTANT");
    String reader = memberAs("a-reader", "READER");

    assertEquals(200, change(admin, books, "ACCOUNTANT").status(), "bookkeeper -> tax adviser");
    assertEquals("ACCOUNTANT", roleOf(books));
    assertEquals(200, change(admin, adviser, "READER").status(), "tax adviser -> reader");
    assertEquals("READER", roleOf(adviser));
    assertEquals(200, change(admin, reader, "BOOKKEEPER").status(), "reader -> bookkeeper");
    assertEquals("BOOKKEEPER", roleOf(reader));

    notManageable(change(admin, reader, "ADMIN"), "bookkeeper -> admin");
    notManageable(change(admin, books, "OWNER"), "tax adviser -> owner");
    assertEquals("BOOKKEEPER", roleOf(reader), "unchanged by the refusal");
    assertEquals("ACCOUNTANT", roleOf(books), "unchanged by the refusal");
  }

  @Test
  void anAdministratorNeitherChangesNorRemovesOwnersAndAdministrators() throws Exception {
    company("b");
    String admin = memberAs("b-admin", "ADMIN");
    String otherAdmin = memberAs("b-admin2", "ADMIN");
    String coOwner = memberAs("b-owner2", "OWNER");

    notManageable(change(admin, otherAdmin, "BOOKKEEPER"), "admin -> bookkeeper");
    notManageable(change(admin, coOwner, "READER"), "owner -> reader");
    notManageable(remove(admin, otherAdmin), "remove an admin");
    notManageable(remove(admin, coOwner), "remove an owner");
    assertEquals("ADMIN", roleOf(otherAdmin));
    assertEquals("OWNER", roleOf(coOwner));
  }

  @Test
  void anAdministratorRemovesExistingBookkeepersTaxAdvisersAndReaders() throws Exception {
    company("c");
    String admin = memberAs("c-admin", "ADMIN");
    for (String role : new String[] {"BOOKKEEPER", "ACCOUNTANT", "READER"}) {
      String member = memberAs("c-" + role.toLowerCase(java.util.Locale.ROOT), role);
      Reply removed = remove(admin, member);
      assertEquals(200, removed.status(), role + ": " + removed.body());
      assertNull(roleOf(member), role + " is no longer a member");
    }
  }

  @Test
  void anOwnerChangesAndRemovesEveryRole() throws Exception {
    company("d");
    String admin = memberAs("d-admin", "ADMIN");
    String books = memberAs("d-books", "BOOKKEEPER");

    assertEquals(200, change(owner, admin, "BOOKKEEPER").status(), "admin -> bookkeeper");
    assertEquals("BOOKKEEPER", roleOf(admin));
    assertEquals(200, change(owner, books, "ADMIN").status(), "bookkeeper -> admin");
    assertEquals("ADMIN", roleOf(books));
    assertEquals(200, change(owner, books, "ACCOUNTANT").status(), "admin -> tax adviser");
    assertEquals("ACCOUNTANT", roleOf(books));
    assertEquals(200, remove(owner, admin).status(), "remove a bookkeeper");
    assertNull(roleOf(admin));
    assertEquals(200, remove(owner, books).status(), "remove a tax adviser");
    assertNull(roleOf(books));
  }

  @Test
  void bookkeepersAndTaxAdvisersManageNobodyButMayLeave() throws Exception {
    company("e");
    String books = memberAs("e-books", "BOOKKEEPER");
    String adviser = memberAs("e-adviser", "ACCOUNTANT");
    String reader = memberAs("e-reader", "READER");

    for (String actor : new String[] {books, adviser}) {
      Reply changed = change(actor, reader, "BOOKKEEPER");
      assertEquals(403, changed.status(), changed.body());
      Reply removed = remove(actor, reader);
      assertEquals(403, removed.status(), removed.body());
    }
    // A tax adviser is read-only: the tenant filter refuses its writes with the read-only code.
    Reply adviserChange = change(adviser, reader, "BOOKKEEPER");
    assertEquals(
        "saas.roleReadOnly",
        adviserChange.json().path("code").asText(),
        "tax adviser PUT member: " + adviserChange.body());
    Reply adviserRemove = remove(adviser, reader);
    assertEquals(
        "saas.roleReadOnly",
        adviserRemove.json().path("code").asText(),
        "tax adviser DELETE member: " + adviserRemove.body());
    assertEquals("READER", roleOf(reader));

    Reply left = remove(adviser, adviser);
    assertEquals(200, left.status(), "a tax adviser leaves the company: " + left.body());
    assertNull(roleOf(adviser));
    assertEquals(200, remove(books, books).status(), "a bookkeeper leaves the company");
    assertNull(roleOf(books));
  }
}
