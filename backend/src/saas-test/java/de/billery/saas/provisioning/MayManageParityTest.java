package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.saas.identity.Role;
import de.billery.saas.tenant.TenantContext;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Who may hand out, change or take away which role (#168): {@link Permissions#mayManage} says for
 * every pair of acting role and target role exactly what the {@code manageable} table of the shared
 * fixture says ({@code src/test/resources/role-parity/capabilities.json}). The frontend's {@code
 * manageableRoles} is checked against the same table ({@code utils/roles.spec.ts}), so team
 * settings offer exactly what the backend accepts.
 */
class MayManageParityTest {

  private static final Path PARITY = Path.of("src/test/resources/role-parity/capabilities.json");

  @AfterEach
  void clear() {
    TenantContext.clear();
  }

  /** A role by its code, asserted to exist (BOOKKEEPER is new in #168). */
  private static Role role(String code) {
    return assertDoesNotThrow(() -> Role.valueOf(code), "the role " + code + " exists");
  }

  @Test
  void mayManageMatchesTheManageableTableForEveryPairOfRoles() throws Exception {
    JsonNode fixture = new ObjectMapper().readTree(PARITY.toFile());
    List<String> codes = new ArrayList<>();
    fixture.get("roles").forEach(code -> codes.add(code.asText()));
    assertEquals(5, codes.size(), "the five roles of the fixture");
    List<String> problems = new ArrayList<>();
    for (String acting : codes) {
      Set<String> manageable = new HashSet<>();
      fixture.get("manageable").get(acting).forEach(code -> manageable.add(code.asText()));
      Role actingRole = role(acting);
      TenantContext.set(1, UUID.randomUUID().toString(), "a@example.com", actingRole);
      for (String target : codes) {
        boolean expected = manageable.contains(target);
        boolean actual = Permissions.mayManage(role(target));
        if (expected != actual) {
          problems.add(acting + " -> " + target + ": expected " + expected + " but was " + actual);
        }
      }
      TenantContext.clear();
    }
    assertTrue(problems.isEmpty(), String.join("\n", problems));
  }
}
