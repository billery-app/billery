package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The SaaS company import creates a new company (#172), over HTTP against PostgreSQL: an export
 * imported while the active company holds data lands in a new company named after the exported
 * owner; an empty active company still takes it over itself.
 */
class SaasCompanyImportTest extends SaasCompanyImportTestBase {

  @Test
  void aFilledCompanyImportsTheExportIntoANewCompany172() throws Exception {
    String owner = token(idpA, "import-owner", "import@example.com");
    int a = created(owner, "Quelle GmbH", null);
    String logo = fill(owner, a, "Quelle GmbH", PNG);
    String customersOfA = get("/api/customers/page?page=0&size=20", owner, a).body();
    byte[] export = export(owner, a, null);
    List<String> auditBefore = audit(a);
    int tenantsBefore = tenants();

    Reply imported = importInto(owner, a, export, Extra.NONE);

    assertEquals(200, imported.status(), "#172: into a new company, " + imported.body());
    int c = tenantOf(imported);
    assertTrue(c > 0 && c != a, "the report names the new company: " + imported.body());
    assertEquals(tenantsBefore + 1, tenants());
    assertEquals("Quelle GmbH", tenantName(c), "named after the exported owner");
    assertTrue(get("/api/customers/page?page=0&size=20", owner, c).body().contains("Importkunde"));
    String moved = get("/api/owners/primary", owner, c).json().get("logoUrl").asText();
    assertTrue(moved.startsWith("/uploads/" + c + "/"), moved);
    assertArrayEquals(PNG, fetch(url(moved)).body(), "C's own copy of the logo");
    assertTrue(history(c).contains("IMPORTED"), history(c).toString());
    List<String> auditOfC = audit(c);
    assertTrue(auditOfC.contains("TENANT_CREATED"), auditOfC.toString());
    assertTrue(
        auditOfC.indexOf("TENANT_CREATED") < auditOfC.indexOf("COMPANY_IMPORTED"),
        auditOfC.toString());

    assertEquals(auditBefore, audit(a), "the source's administration log is unchanged");
    assertEquals(logo, get("/api/owners/primary", owner, a).json().get("logoUrl").asText());
    assertArrayEquals(PNG, fetch(url(logo)).body(), "A keeps its logo");
    assertEquals(customersOfA, get("/api/customers/page?page=0&size=20", owner, a).body());
  }

  @Test
  void anEmptyActiveCompanyStillTakesTheExportItself172() throws Exception {
    String owner = token(idpA, "import-empty", "empty@example.com");
    int a = created(owner, "Voll GmbH", null);
    fill(owner, a, "Voll GmbH", PNG);
    byte[] export = export(owner, a, null);
    int b = created(owner, "Leer GmbH", null);
    int tenantsBefore = tenants();

    Reply imported = importInto(owner, b, export, Extra.NONE);

    assertEquals(200, imported.status(), imported.body());
    assertEquals(b, tenantOf(imported), "#172: the report names the active company");
    assertEquals(tenantsBefore, tenants(), "no further company");
    assertTrue(get("/api/customers/page?page=0&size=20", owner, b).body().contains("Importkunde"));
  }

  @Test
  void theNewCompanyIsNamedAfterTheExportedOwner172() throws Exception {
    String owner = token(idpA, "import-names", "names@example.com");
    int a = created(owner, "Namensquelle GmbH", null);
    fill(owner, a, "Namensquelle GmbH", PNG);
    byte[] export = export(owner, a, null);
    String owners = "tables/owner.jsonl";

    int byPerson =
        imported(
            owner, a, rewrite(export, owners, rows -> withColumn(rows, "company_name", ""), false));
    assertEquals("Nora Name", tenantName(byPerson), "first and last name without a company name");

    String tooLong = "X".repeat(280);
    int cut =
        imported(
            owner,
            a,
            rewrite(export, owners, rows -> withColumn(rows, "company_name", tooLong), false));
    assertEquals("X".repeat(255), tenantName(cut), "cut to 255 characters");

    int unnamed = imported(owner, a, rewrite(export, owners, rows -> "", false));
    String standard = tenantName(unnamed);
    assertFalse(standard.isBlank(), "a valid standard name without owner");
    assertTrue(standard.length() <= 255, standard);
  }

  /**
   * PostgreSQL counts the 255 characters of {@code tenant.name} in code points, Java's {@code
   * String.length()} in UTF-16 units: a name of 255 emojis (510 units) is valid and stays whole, a
   * longer one is cut at 255 code points without splitting a surrogate pair.
   */
  @Test
  void aNameWithEmojisIsCountedInCodePoints172() throws Exception {
    String owner = token(idpA, "import-emoji", "emoji@example.com");
    int a = created(owner, "Emojiquelle GmbH", null);
    fill(owner, a, "Emojiquelle GmbH", PNG);
    byte[] export = export(owner, a, null);
    String owners = "tables/owner.jsonl";

    String valid = "\uD83D\uDE00".repeat(255);
    int whole =
        imported(
            owner,
            a,
            rewrite(export, owners, rows -> withColumn(rows, "company_name", valid), false));
    assertEquals(valid, tenantName(whole), "a valid name of 255 code points is not shortened");

    String tooLong = "\uD83D\uDE00".repeat(300);
    int cut =
        imported(
            owner,
            a,
            rewrite(export, owners, rows -> withColumn(rows, "company_name", tooLong), false));
    assertEquals(valid, tenantName(cut), "cut to 255 code points, no broken surrogate");
  }

  /** Imports into the filled company; returns the new company. */
  private int imported(String owner, int tenant, byte[] export) throws Exception {
    Reply imported = importInto(owner, tenant, export, Extra.NONE);
    assertEquals(200, imported.status(), "#172: into a new company, " + imported.body());
    int created = tenantOf(imported);
    assertTrue(created > 0 && created != tenant, imported.body());
    return created;
  }
}
