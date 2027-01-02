package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

/**
 * The operator's contract documents and the SaaS company import (#172): an import that creates a
 * company needs the current versions of the configured documents (headers {@code
 * X-Billery-Terms-Version} / {@code X-Billery-Dpa-Version}) and records their acceptance in the new
 * company, like a sign-up. The subclasses configure both documents, or only one.
 */
abstract class SaasCompanyImportLegalBase extends SaasCompanyImportTestBase {

  /**
   * Imports from a filled company: refused without and with wrong versions, created with the
   * current ones.
   *
   * @param terms the configured terms version, null when no terms are configured
   * @param dpa the configured AV-Vertrag version, null when none is configured
   * @param accepted the recorded acceptance ({@code LEGAL_ACCEPTED} details)
   */
  void importNeedsTheCurrentVersions(String terms, String dpa, String accepted) throws Exception {
    String owner =
        token(idpA, "legal-import-" + System.nanoTime(), System.nanoTime() + "@example.com");
    String versions =
        (terms == null ? "" : ",\"termsVersion\":\"" + terms + "\"")
            + (dpa == null ? "" : ",\"dpaVersion\":\"" + dpa + "\"");
    Reply signedUp = signUp(owner, "{\"name\":\"Vertrag Quelle\"" + versions + "}", null);
    assertEquals(201, signedUp.status(), "the source needs the versions too: " + signedUp.body());
    int a = signedUp.json().get("tenantId").asInt();
    fill(owner, a, "Vertrag Quelle", PNG);
    byte[] export = export(owner, a, null);
    List<String> auditBefore = audit(a);
    int tenants = tenants();

    refused(importInto(owner, a, export, Extra.NONE), "without versions");
    Extra old = new Extra(null, null, terms == null ? null : "2000-01", dpa == null ? null : "0.1");
    refused(importInto(owner, a, export, old), "with old versions");
    assertEquals(tenants, tenants(), "no company without the acceptance");
    assertEquals(auditBefore, audit(a));

    Reply imported = importInto(owner, a, export, new Extra(null, null, terms, dpa));
    assertEquals(200, imported.status(), "#172: into a new company, " + imported.body());
    int c = tenantOf(imported);
    assertTrue(c > 0 && c != a, imported.body());
    assertEquals(
        List.of(accepted),
        rows(
            "SELECT details FROM tenant_audit WHERE tenant_id = "
                + c
                + " AND action = 'LEGAL_ACCEPTED' ORDER BY id"),
        "the acceptance is recorded with the new company");
    assertEquals(auditBefore, audit(a), "the source's administration log is unchanged");
  }

  private static void refused(Reply reply, String how) throws Exception {
    assertEquals(400, reply.status(), "#172 " + how + ": " + reply.body());
    assertEquals("saas.legalAcceptanceRequired", reply.json().path("code").asText(), reply.body());
  }
}
