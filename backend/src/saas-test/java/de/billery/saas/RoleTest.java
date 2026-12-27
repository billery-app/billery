package de.billery.saas;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.saas.identity.Role;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * The five SaaS roles (#168): which HTTP methods the tenant filter lets each role use, and the one
 * mapping role → capabilities next to {@link Role}. The frontend reads the same fixture ({@code
 * src/test/resources/role-parity/capabilities.json}, {@code utils/roles.spec.ts}), so both sides
 * give every role the same capabilities.
 */
class RoleTest {

  private static final Path PARITY = Path.of("src/test/resources/role-parity/capabilities.json");

  /** A role by its code, asserted to exist (BOOKKEEPER is new in #168). */
  private static Role role(String code) {
    return assertDoesNotThrow(() -> Role.valueOf(code), "the role " + code + " exists");
  }

  @Test
  void theReadOnlyRolesMayOnlyReadTheWritingRolesMayAlsoWrite() {
    for (String read : new String[] {"GET", "HEAD", "OPTIONS"}) {
      for (String code : List.of("OWNER", "ADMIN", "BOOKKEEPER", "ACCOUNTANT", "READER")) {
        assertTrue(role(code).allows(read), code + " " + read);
      }
    }
    for (String write : new String[] {"POST", "PUT", "PATCH", "DELETE"}) {
      assertFalse(Role.READER.allows(write), "READER " + write);
      assertFalse(Role.ACCOUNTANT.allows(write), "a tax adviser only reads: " + write);
      assertTrue(role("BOOKKEEPER").allows(write), "BOOKKEEPER " + write);
      assertTrue(Role.ADMIN.allows(write), "ADMIN " + write);
      assertTrue(Role.OWNER.allows(write), "OWNER " + write);
    }
  }

  @Test
  void thereAreExactlyTheFiveRolesOfTheFixture() throws Exception {
    JsonNode fixture = new ObjectMapper().readTree(PARITY.toFile());
    List<String> expected = new ArrayList<>();
    fixture.get("roles").forEach(code -> expected.add(code.asText()));
    List<String> actual = new ArrayList<>();
    for (Role value : Role.values()) {
      actual.add(value.name());
    }
    assertEquals(expected, actual);
  }

  @Test
  void everyRoleHasExactlyTheCapabilitiesOfTheFixture() throws Exception {
    JsonNode fixture = new ObjectMapper().readTree(PARITY.toFile());
    Method capabilities =
        assertDoesNotThrow(
            () -> Role.class.getMethod("capabilities"),
            "Role#capabilities() is the one mapping role -> capabilities");
    List<String> problems = new ArrayList<>();
    for (String code : List.of("OWNER", "ADMIN", "BOOKKEEPER", "ACCOUNTANT", "READER")) {
      TreeSet<String> expected = new TreeSet<>();
      fixture.get("capabilities").get(code).forEach(name -> expected.add(name.asText()));
      Object value = capabilities.invoke(role(code));
      assertInstanceOf(Collection.class, value, "Role#capabilities() returns a collection");
      TreeSet<String> actual = new TreeSet<>();
      for (Object capability : (Collection<?>) value) {
        actual.add(capability instanceof Enum<?> e ? e.name() : String.valueOf(capability));
      }
      if (!expected.equals(actual)) {
        problems.add(code + ": expected " + expected + " but was " + actual);
      }
    }
    assertTrue(problems.isEmpty(), String.join("\n", problems));
  }
}
