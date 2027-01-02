package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A SaaS company import that creates a company is a sign-up (#172): it counts once for the user,
 * the source address and the system, and it is refused like one at the limits (409 / 429) without
 * creating a company or keeping an upload. An import into the empty active company counts nothing.
 */
class SaasCompanyImportLimitsTest extends SaasCompanyImportTestBase {

  private static final int OWNED = 3;
  private static final int PER_USER = 2;
  private static final int PER_SOURCE = 2;
  private static final int PER_DAY = 4;

  static {
    signUpLimits =
        Map.of(
            "billery.max-companies-per-user", OWNED,
            "billery.signups-per-user-per-day", PER_USER,
            "billery.signups-per-ip", PER_SOURCE,
            "billery.signups-per-day", PER_DAY);
    localFileStore = true;
  }

  @AfterAll
  static void reset() {
    signUpLimits = Map.of();
    localFileStore = false;
  }

  /** Every test starts on a new day, before it creates its first company. */
  @BeforeEach
  void newDay() throws Exception {
    admin("DELETE FROM daily_quota");
  }

  private int sources;
  private String owner;
  private int source;
  private byte[] export;
  private String logoPath;

  private String newSource() {
    return "198.51.100." + (++sources);
  }

  private static String user(String name) {
    return token(idpA, name + "-" + System.nanoTime(), name + System.nanoTime() + "@example.com");
  }

  /** The owner's filled company (the logo positively in the directory), exported. */
  private void filledSource(String from) throws Exception {
    owner = user("limits");
    source = created(owner, "Limit Quelle", from);
    logoPath = storedPath(fill(owner, source, "Limit Quelle", PNG));
    assertTrue(storedFiles().contains(logoPath), logoPath + " in " + storedFiles());
    export = export(owner, source, null);
  }

  /** The import from the filled company is refused, and nothing of it remains. */
  private void refused(String from, int status, String code) throws Exception {
    int tenants = tenants();
    Set<String> files = storedFiles();
    assertTrue(files.contains(logoPath), "the source's logo is stored: " + logoPath + " " + files);
    Map<String, String> quota = signUps();

    Reply reply = importInto(owner, source, export, new Extra(null, from, null, null));

    assertEquals(status, reply.status(), reply.body());
    assertEquals(code, reply.json().path("code").asText(), reply.body());
    assertEquals(tenants, tenants(), "no company created");
    assertEquals(files, storedFiles(), "no upload kept");
    assertEquals(quota, signUps(), "nothing counted");
  }

  @Test
  void anImportIntoANewCompanyCountsOnceAndIntoAnEmptyOneNothing172() throws Exception {
    filledSource(newSource());
    Map<String, String> before = signUps();

    Reply imported = importInto(owner, source, export, new Extra(null, newSource(), null, null));

    assertEquals(200, imported.status(), "#172: into a new company, " + imported.body());
    assertEquals(3, before.size(), "the source counted for user, source and system: " + before);
    Map<String, String> expected = new TreeMap<>();
    before.forEach(
        (scope, used) -> expected.put(scope, Integer.toString(Integer.parseInt(used) + 1)));
    assertEquals(expected, signUps(), "one sign-up for user, source and system");

    newDay();
    int empty = created(owner, "Limit Leer", newSource());
    Map<String, String> withEmpty = signUps();
    Reply direct = importInto(owner, empty, export, new Extra(null, newSource(), null, null));
    assertEquals(200, direct.status(), direct.body());
    assertEquals(empty, tenantOf(direct), "the empty company took it over");
    assertEquals(withEmpty, signUps(), "an import into the empty company counts nothing");
  }

  @Test
  void theCompaniesAUserMayOwnAreRespected172() throws Exception {
    filledSource(newSource());
    created(owner, "Zweite", newSource());
    newDay();
    created(owner, "Dritte", newSource());
    newDay();
    refused(newSource(), 409, "saas.tooManyCompanies");
  }

  @Test
  void theDailyLimitOfTheUserIsRespected172() throws Exception {
    filledSource(newSource());
    created(owner, "Zweite", newSource());
    refused(newSource(), 429, "saas.signupLimitUser");
  }

  @Test
  void theDailyLimitOfTheSourceIsRespected172() throws Exception {
    String office = "203.0.113.72";
    filledSource(office);
    created(user("neighbour"), "Nachbar", office);
    refused(office, 429, "saas.signupLimitIp");
  }

  @Test
  void theDailyLimitOfTheSystemIsRespected172() throws Exception {
    filledSource(newSource());
    for (int i = 1; i < PER_DAY; i++) {
      created(user("system" + i), "System " + i, newSource());
    }
    refused(newSource(), 429, "saas.signupLimitSystem");
  }
}
