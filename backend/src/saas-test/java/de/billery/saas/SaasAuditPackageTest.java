package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.export.OfficeText;
import de.billery.export.ProcedureText;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * #75 in the SaaS: the Verfahrensdokumentation says "SaaS", lists every member with their role,
 * names the company's upload storage (S3 with {@code S3_TEST_URL}, else the local directory) and
 * its sender account, and carries no secret of the company or of the installation. The package
 * holds the same document as the single download, in DOCX (default) and ODT. No message names an
 * answer; secrets are reported by their check id only.
 */
class SaasAuditPackageTest extends SaasApiTestBase {

  private static final String OWNER_EMAIL = "kontakt@nordlicht.example";
  private static final String SENDER = "rechnungen@versand-nordlicht.example";
  private static final String SMTP_USER = "smtp-user-nordlicht-0815";
  private static final String SMTP_PASSWORD = "Smtp-Geheim-Nordlicht-4711";
  private static final String COMPANY = "Nordlicht Werkstätten";

  /** Member e-mails that say nothing about the role, and the role each has. */
  private static final Map<String, String> MEMBERS = members();

  /** What the document must call each role (checked outside the e-mail). */
  private static final Map<String, Pattern> ROLES = roles();

  private static final String PACKAGE =
      "/api/export/audit-package?from=2026-01-01&to=2026-12-31&documents=false";

  private static Integer tenant;
  private static String owner;

  private static Map<String, String> members() {
    Map<String, String> members = new LinkedHashMap<>();
    members.put("hanna.k@nordlicht-team.example", "OWNER");
    members.put("jonas.p@nordlicht-team.example", "ADMIN");
    members.put("mira.s@nordlicht-team.example", "ACCOUNTANT");
    members.put("lio.b@nordlicht-team.example", "READER");
    return members;
  }

  private static Map<String, Pattern> roles() {
    Map<String, Pattern> roles = new LinkedHashMap<>();
    roles.put("OWNER", ProcedureText.p("inhaber|owner"));
    roles.put("ADMIN", ProcedureText.p("admin"));
    roles.put("ACCOUNTANT", ProcedureText.p("buchhalt|accountant"));
    roles.put(
        "READER", ProcedureText.p("(?<!\\p{L})(?:leser|lesend|lesezugriff|reader)|nur\\s+lesen"));
    return roles;
  }

  /** One company with four members, an owner record and a sender account; created once. */
  private void ensureCompany() throws Exception {
    if (tenant != null) {
      return;
    }
    String ownerToken = null;
    int created = -1;
    for (Map.Entry<String, String> member : MEMBERS.entrySet()) {
      String subject = "audit-" + member.getKey().substring(0, member.getKey().indexOf('@'));
      String token = token(idpA, subject, member.getKey());
      if ("OWNER".equals(member.getValue())) {
        ownerToken = token;
        created = signUp(token, "Betriebspruefung");
      }
    }
    for (Map.Entry<String, String> member : MEMBERS.entrySet()) {
      String subject = "audit-" + member.getKey().substring(0, member.getKey().indexOf('@'));
      member(userId(token(idpA, subject, member.getKey())), created, member.getValue());
    }
    Reply ownerRecord =
        post(
            "/api/owners",
            ownerToken,
            created,
            "{\"firstName\":\"Hanna\",\"lastName\":\"Kowalski\",\"companyName\":\""
                + COMPANY
                + "\",\"companyType\":\"GmbH\",\"postalCode\":\"20095\",\"city\":\"Hamburg\","
                + "\"street\":\"Alsterweg\",\"houseNumber\":42,\"phone\":\"+49 40 5551234\","
                + "\"email\":\""
                + OWNER_EMAIL
                + "\",\"url\":\"https://nordlicht.example\",\"taxId\":\"DE298765431\","
                + "\"iban\":\"DE89370400440532013000\",\"isSmallBusiness\":false}");
    assertEquals(200, ownerRecord.status(), "Firmendaten angelegt");
    Reply account =
        post(
            "/api/mail/accounts",
            ownerToken,
            created,
            "{\"name\":\"Versandkonto Nordlicht\",\"host\":\"127.0.0.1\",\"port\":"
                + smtp.port()
                + ",\"security\":\"STARTTLS\",\"username\":\""
                + SMTP_USER
                + "\",\"password\":\""
                + SMTP_PASSWORD
                + "\",\"fromAddress\":\""
                + SENDER
                + "\",\"fromName\":\"Nordlicht Rechnungen\",\"isDefault\":true}");
    assertEquals(201, account.status(), "Absenderkonto angelegt");
    // only now: a failed set-up above must not leave a half-ready company for the next test
    owner = ownerToken;
    tenant = created;
  }

  private byte[] bytes(String path, String label) throws Exception {
    return bytes(path, owner, label);
  }

  private byte[] bytes(String path, String token, String label) throws Exception {
    String origin = "http://localhost:" + port;
    HttpResponse<byte[]> response =
        HTTP.send(
            HttpRequest.newBuilder(URI.create(origin + path))
                .timeout(Duration.ofSeconds(60))
                .header("Origin", origin)
                .header("Authorization", "Bearer " + token)
                .header("X-Tenant-Id", tenant.toString())
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(200, response.statusCode(), "Status " + label);
    return response.body();
  }

  private byte[] single(String format) throws Exception {
    return bytes(
        "/api/export/procedure-documentation" + (format == null ? "" : "?format=" + format),
        "Einzel-Download " + (format == null ? "ohne format" : format));
  }

  @Test
  void theDocumentNamesSaasTheTeamTheSenderAndTheUploadStorage() throws Exception {
    ensureCompany();
    boolean s3 = S3TestStore.configured();
    Pattern s3Words = ProcedureText.p("(?<!\\p{L})s3(?!\\p{L})|objektspeicher");
    Pattern localWords = ProcedureText.p("lokal|dateisystem|verzeichnis");
    Pattern storage = ProcedureText.label("[^:]*(?:upload|hochgeladen)[^:]*");
    Pattern mode = ProcedureText.label("betriebsart|installationsart");
    List<String> docx = OfficeText.docxParagraphs(single("docx"));
    List<String> odt = OfficeText.odtParagraphs(single("odt"));
    OfficeText.assertSameParagraphs(docx, odt, "SaaS DOCX gegen ODT");
    for (var entry : Map.of("docx", docx, "odt", odt).entrySet()) {
      String f = entry.getKey() + ": ";
      List<String> doc = entry.getValue();
      int at = OfficeText.indexOf(doc, mode, ProcedureText.p("(?<!\\p{L})saas(?!\\p{L})"));
      assertTrue(at >= 0, f + "Betriebsart SaaS");
      assertFalse(
          ProcedureText.p("desktop|self-?host").matcher(doc.get(at)).find(),
          f + "Betriebsart nur SaaS");
      for (Map.Entry<String, String> member : MEMBERS.entrySet()) {
        boolean found = false;
        for (String paragraph : doc) {
          if (!paragraph.contains(member.getKey())) {
            continue;
          }
          String rest = paragraph.replace(member.getKey(), " ");
          boolean own = ROLES.get(member.getValue()).matcher(rest).find();
          for (Map.Entry<String, Pattern> role : ROLES.entrySet()) {
            own &= role.getKey().equals(member.getValue()) || !role.getValue().matcher(rest).find();
          }
          found |= own;
        }
        assertTrue(found, f + "Mitglied mit Rolle " + member.getValue());
      }
      assertTrue(
          ProcedureText.field(doc, ProcedureText.label("e-?mail"), OWNER_EMAIL, SENDER),
          f + "Inhaber-E-Mail");
      assertTrue(
          ProcedureText.field(doc, ProcedureText.label("absender\\w*"), SENDER, OWNER_EMAIL),
          f + "Absenderkonto");
      assertTrue(
          ProcedureText.valueAfter(
              doc, storage, s3 ? s3Words : localWords, s3 ? localWords : s3Words),
          f
              + "Upload-Speicherart "
              + (s3 ? "S3" : "lokal")
              + " eindeutig als Wert nach dem Doppelpunkt");
    }
  }

  @Test
  void thePackageHoldsTheSameDocumentAndNoSecret() throws Exception {
    ensureCompany();
    Map<String, String> secrets = secrets();
    for (String format : new String[] {null, "docx", "odt"}) {
      String expected = format == null ? "docx" : format;
      String label = format == null ? "ohne format" : format;
      byte[] single = single(format);
      byte[] pack = bytes(PACKAGE + (format == null ? "" : "&format=" + format), "Paket " + label);
      byte[] office = null;
      boolean gobd = false;
      for (var entry : OfficeText.entries(pack, "Paket").entrySet()) {
        gobd |= entry.getKey().startsWith("GoBD-Export_") && entry.getKey().endsWith(".zip");
        if (entry.getKey().startsWith("Verfahrensdokumentation")
            && entry.getKey().endsWith("." + expected)) {
          office = entry.getValue();
        }
      }
      assertTrue(gobd, "GoBD-Export im Paket " + label);
      assertTrue(office != null, "Verfahrensdokumentation im Paket " + label);
      OfficeText.assertSameParagraphs(
          OfficeText.paragraphs(expected, single),
          OfficeText.paragraphs(expected, office),
          "SaaS Paket gegen Einzel-Download " + label);
      OfficeText.assertNoSecrets(secrets, OfficeText.deepEntries(single, 3, "Dokument"), label);
      OfficeText.assertNoSecrets(secrets, OfficeText.deepEntries(pack, 3, "Paket"), label);
    }
  }

  /**
   * The tax adviser (#168) neither manages the team nor sees the mail accounts in full, but the
   * document in their package must be the owner's, with every member and sender: a silently shorter
   * list would be a wrong Verfahrensdokumentation.
   */
  @Test
  void theTaxAdvisersPackageHoldsTheSameDocumentAsTheOwners() throws Exception {
    ensureCompany();
    String adviser = token(idpA, "audit-mira.s", "mira.s@nordlicht-team.example");
    assertEquals(403, get("/api/tenant/members", adviser, tenant).status(), "kein Teamzugriff");
    for (String format : new String[] {"docx", "odt"}) {
      String path = PACKAGE + "&format=" + format;
      List<String> expected = documentIn(bytes(path, "Paket Inhaber"), format);
      for (String member : MEMBERS.keySet()) {
        assertTrue(expected.stream().anyMatch(p -> p.contains(member)), "Mitglied im Dokument");
      }
      OfficeText.assertSameParagraphs(
          expected,
          documentIn(bytes(path, adviser, "Paket Steuerberatung"), format),
          "Paket Inhaber gegen Steuerberatung " + format);
    }
  }

  private static List<String> documentIn(byte[] pack, String format) throws Exception {
    for (var entry : OfficeText.entries(pack, "Paket").entrySet()) {
      if (entry.getKey().startsWith("Verfahrensdokumentation")) {
        return OfficeText.paragraphs(format, entry.getValue());
      }
    }
    throw new AssertionError("Verfahrensdokumentation im Paket " + format);
  }

  /** The secrets of the company and of the installation, by check id; short values are left out. */
  private static Map<String, String> secrets() {
    Map<String, String> secrets = new LinkedHashMap<>();
    secrets.put("smtp-benutzer", SMTP_USER);
    secrets.put("smtp-passwort", SMTP_PASSWORD);
    secrets.put("rls-test", "rls-test");
    secrets.put("files-secret", FILES_SECRET);
    Matcher password = Pattern.compile("[?&]password=([^&]+)").matcher(ADMIN_URL);
    if (password.find() && password.group(1).length() >= OfficeText.MIN_SECRET_LENGTH) {
      secrets.put("postgres-passwort", password.group(1));
    }
    if (S3TestStore.configured()) {
      for (var key :
          Map.of(
                  "s3-access-key", S3TestStore.CONFIGURED.accessKey(),
                  "s3-secret-key", S3TestStore.CONFIGURED.secretKey())
              .entrySet()) {
        if (key.getValue().length() >= OfficeText.MIN_SECRET_LENGTH) {
          secrets.put(key.getKey(), key.getValue());
        }
      }
    }
    return secrets;
  }
}
