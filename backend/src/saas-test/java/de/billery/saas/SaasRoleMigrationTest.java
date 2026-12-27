package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.db.Database;
import de.billery.db.TestDatabaseConfig;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The SaaS migration of the role model (#168) on a real PostgreSQL: a database of the release
 * before it, with accountants as members and invitees, is migrated; afterwards every member and
 * open invitation that was {@code ACCOUNTANT} is {@code BOOKKEEPER} (nobody loses a permission), an
 * accepted invitation stays as it was, no other role changes, both check constraints accept {@code
 * BOOKKEEPER} and {@code ACCOUNTANT}, and nothing is written to {@code tenant_audit} (a product
 * migration, not a team action).
 *
 * <p>The migration is found by its content (the only SaaS migration that mentions {@code
 * BOOKKEEPER}), so its number may change when #75 adds a migration of its own.
 */
@EnabledIfEnvironmentVariable(named = "POSTGRES_TEST_URL", matches = ".+")
class SaasRoleMigrationTest {

  private static final Pattern VERSION = Pattern.compile("V(\\d+)__[^/]*\\.sql$");

  private static final String OWNER = "00000000-0000-0000-0000-000000000001";
  private static final String ADMIN = "00000000-0000-0000-0000-000000000002";
  private static final String ACCOUNTANT = "00000000-0000-0000-0000-000000000003";
  private static final String READER = "00000000-0000-0000-0000-000000000004";

  @BeforeAll
  static void connect() {
    Database.setDbPath(System.getenv("POSTGRES_TEST_URL"));
  }

  @AfterAll
  static void restore() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @Test
  void accountantsBecomeBookkeepersAndTheNewRolesAreAccepted() throws Exception {
    Map<Integer, String> migrations = saasMigrations();
    List<Integer> roleMigrations = new ArrayList<>();
    migrations.forEach(
        (version, sql) -> {
          if (sql.contains("BOOKKEEPER")) {
            roleMigrations.add(version);
          }
        });
    assertEquals(
        1,
        roleMigrations.size(),
        "exactly one SaaS migration introduces BOOKKEEPER: " + roleMigrations);
    int roleMigration = roleMigrations.get(0);
    int before =
        migrations.keySet().stream()
            .filter(v -> v < roleMigration)
            .max(Integer::compare)
            .orElseThrow();

    execute("DROP SCHEMA public CASCADE", "CREATE SCHEMA public");
    flyway("db/migration", "flyway_schema_history", "1", null).migrate();
    flyway("db/migration-saas", "flyway_schema_history_saas", "0", Integer.toString(before))
        .migrate();
    seedTheReleaseBefore();

    flyway("db/migration-saas", "flyway_schema_history_saas", "0", null).migrate();

    assertEquals(
        Map.of(OWNER, "OWNER", ADMIN, "ADMIN", ACCOUNTANT, "BOOKKEEPER", READER, "READER"),
        rows("SELECT user_id::text, role FROM tenant_member WHERE tenant_id = 2"),
        "members: accountants are bookkeepers, nobody else changes");
    assertEquals(
        Map.of(
            "open-accountant@example.com", "BOOKKEEPER",
            "open-reader@example.com", "READER",
            "open-admin@example.com", "ADMIN",
            "accepted-accountant@example.com", "ACCOUNTANT",
            "expired-accountant@example.com", "ACCOUNTANT"),
        rows("SELECT email, role FROM tenant_invitation WHERE tenant_id = 2"),
        "invitations: open accountants are bookkeepers, accepted and expired ones stay as they were");
    assertEquals(
        Map.of("accepted-accountant@example.com", "2026-11-02 10:00:00"),
        rows(
            "SELECT email, to_char(accepted_at, 'YYYY-MM-DD HH24:MI:SS') FROM tenant_invitation"
                + " WHERE accepted_at IS NOT NULL"),
        "the accepted invitation keeps its acceptance");
    assertEquals(Map.of(), rows("SELECT id::text, action FROM tenant_audit"), "no audit entries");

    // Both check constraints accept the two codes.
    Map<String, String> newMembers =
        Map.of(
            "BOOKKEEPER", "00000000-0000-0000-0000-000000000005",
            "ACCOUNTANT", "00000000-0000-0000-0000-000000000006");
    for (Map.Entry<String, String> member : newMembers.entrySet()) {
      String role = member.getKey();
      String id = member.getValue();
      assertDoesNotThrow(
          () ->
              execute(
                  "INSERT INTO app_user (id, email) VALUES ('" + id + "', '" + role + "-new@x.de')",
                  "INSERT INTO tenant_member (tenant_id, user_id, role) VALUES (2, '"
                      + id
                      + "', '"
                      + role
                      + "')",
                  "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by) VALUES (2, '"
                      + role
                      + "-new@x.de', '"
                      + role
                      + "', '"
                      + OWNER
                      + "')"),
          "the constraints accept " + role);
    }
    SQLException unknown =
        assertThrows(
            SQLException.class,
            () ->
                execute(
                    "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by)"
                        + " VALUES (2, 'boss@x.de', 'BOSS', '"
                        + OWNER
                        + "')"));
    assertTrue(unknown.getMessage().contains("check"), unknown.getMessage());
  }

  /** One company as the release before the migration knows it. */
  private static void seedTheReleaseBefore() throws SQLException {
    execute(
        "INSERT INTO tenant (id, name) VALUES (2, 'Rollen GmbH')",
        "INSERT INTO app_user (id, email) VALUES"
            + " ('"
            + OWNER
            + "', 'owner@x.de'), ('"
            + ADMIN
            + "', 'admin@x.de'),"
            + " ('"
            + ACCOUNTANT
            + "', 'accountant@x.de'), ('"
            + READER
            + "', 'reader@x.de')",
        "INSERT INTO tenant_member (tenant_id, user_id, role) VALUES"
            + " (2, '"
            + OWNER
            + "', 'OWNER'), (2, '"
            + ADMIN
            + "', 'ADMIN'),"
            + " (2, '"
            + ACCOUNTANT
            + "', 'ACCOUNTANT'), (2, '"
            + READER
            + "', 'READER')",
        "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by, accepted_at) VALUES"
            + " (2, 'open-accountant@example.com', 'ACCOUNTANT', '"
            + OWNER
            + "', NULL),"
            + " (2, 'open-reader@example.com', 'READER', '"
            + OWNER
            + "', NULL),"
            + " (2, 'open-admin@example.com', 'ADMIN', '"
            + OWNER
            + "', NULL),"
            + " (2, 'accepted-accountant@example.com', 'ACCOUNTANT', '"
            + OWNER
            + "',"
            + " TIMESTAMP '2026-11-02 10:00:00')",
        "INSERT INTO tenant_invitation (tenant_id, email, role, invited_by, created_at, expires_at)"
            + " VALUES (2, 'expired-accountant@example.com', 'ACCOUNTANT', '"
            + OWNER
            + "', TIMESTAMP '2026-01-01 10:00:00', TIMESTAMP '2026-01-15 10:00:00')");
  }

  private static Flyway flyway(String location, String table, String baseline, String target) {
    var configuration =
        Flyway.configure()
            .dataSource(Database.migrationDataSource())
            .locations("classpath:" + location)
            .table(table)
            .baselineOnMigrate(true)
            .baselineVersion(baseline);
    if (target != null) {
      configuration.target(MigrationVersion.fromVersion(target));
    }
    return configuration.load();
  }

  /** The SaaS migrations by version, with their SQL. */
  private static Map<Integer, String> saasMigrations() throws IOException {
    Map<Integer, String> migrations = new LinkedHashMap<>();
    for (Resource resource :
        new PathMatchingResourcePatternResolver()
            .getResources("classpath:db/migration-saas/**/V*.sql")) {
      Matcher matcher = VERSION.matcher(resource.getURL().toString());
      assertTrue(matcher.find(), resource.toString());
      try (InputStream in = resource.getInputStream()) {
        migrations.put(
            Integer.parseInt(matcher.group(1)),
            new String(in.readAllBytes(), StandardCharsets.UTF_8));
      }
    }
    return migrations;
  }

  private static Map<String, String> rows(String sql) throws SQLException {
    Map<String, String> rows = new LinkedHashMap<>();
    try (Connection conn = Database.getConnection();
        Statement stmt = conn.createStatement();
        ResultSet rs = stmt.executeQuery(sql)) {
      while (rs.next()) {
        rows.put(rs.getString(1), rs.getString(2));
      }
    }
    return rows;
  }

  private static void execute(String... statements) throws SQLException {
    try (Connection conn = Database.getConnection();
        Statement stmt = conn.createStatement()) {
      for (String sql : statements) {
        stmt.execute(sql);
      }
    }
  }
}
