package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Permissions are asked as capabilities, never decided by role name (#168): outside {@code
 * identity/Role.java} (with the one mapping role → capabilities) and {@code
 * provisioning/Permissions.java}, no SaaS class compares the acting role with a {@code Role}
 * constant ({@code ==}, {@code !=}, {@code equals} in either direction, {@code Objects.equals}),
 * asks {@code Role.X.allows(...)}, collects roles to compare against ({@code Set.of(Role.X, ...)})
 * or calls {@code Permissions.require(Role...)}, also when the call spans several lines. Callers
 * ask for a capability ({@code ManagerAccess} in the core). Reading or storing a role as data stays
 * allowed: a membership, an invitation, the role names of a mail, and the last-owner rule of {@code
 * MemberService} (it counts the owners).
 *
 * <p>The scanner reads whole files with comments removed, so a call split over lines is found and a
 * Javadoc example is not; its own samples below pin what it finds and what it leaves alone.
 */
class RoleDecisionsTest {

  private static final Path SAAS = Path.of("src/saas/java/de/billery/saas");

  /** Where role decisions belong. */
  private static final Set<String> DECIDERS =
      Set.of("identity/Role.java", "provisioning/Permissions.java");

  private static final String CONSTANT = "\\bRole\\s*\\.\\s*[A-Z][A-Z_]*\\b(?!\\s*\\()";

  private static final List<Pattern> DECISIONS =
      List.of(
          Pattern.compile("[=!]=\\s*" + CONSTANT),
          Pattern.compile("\\b" + CONSTANT + "\\s*[=!]="),
          Pattern.compile("\\b" + CONSTANT + "\\s*\\.\\s*(equals|allows)\\s*\\("),
          Pattern.compile("\\.\\s*equals\\s*\\(\\s*" + CONSTANT + "\\s*\\)"),
          Pattern.compile("\\bObjects\\s*\\.\\s*equals\\s*\\([^;]*?\\b" + CONSTANT),
          Pattern.compile("\\bPermissions\\s*\\.\\s*require\\s*\\(\\s*" + CONSTANT),
          Pattern.compile("\\b(EnumSet|Set|List)\\s*\\.\\s*of\\s*\\(\\s*" + CONSTANT),
          Pattern.compile("(?m)^\\s*import\\s+static\\s+de\\.billery\\.saas\\.identity\\.Role\\."));

  /**
   * The role decisions in one source file.
   *
   * @param file the path below {@code de/billery/saas}, for the last-owner exception
   * @param source the file content
   * @return "line: code" per line with a decision
   */
  static List<String> decisions(String file, String source) {
    String code = withoutCommentsAndStrings(source);
    Map<Integer, String> found = new TreeMap<>();
    for (Pattern pattern : DECISIONS) {
      Matcher matcher = pattern.matcher(code);
      while (matcher.find()) {
        int line = lineOf(code, matcher.start());
        String text = lineText(code, line);
        if (!lastOwnerRule(file, text)) {
          found.put(line, line + ": " + text);
        }
      }
    }
    return new ArrayList<>(found.values());
  }

  /** The last-owner rule: a stored role compared with OWNER while the owners are counted. */
  private static boolean lastOwnerRule(String file, String line) {
    return "provisioning/MemberService.java".equals(file)
        && line.contains("owners()")
        && line.replaceAll("Role\\.OWNER", "").indexOf("Role.") < 0;
  }

  /** Blanks comments and the content of string literals (keeping line breaks and quotes). */
  private static String withoutCommentsAndStrings(String source) {
    StringBuilder out = new StringBuilder(source.length());
    int i = 0;
    while (i < source.length()) {
      char c = source.charAt(i);
      if (source.startsWith("\"\"\"", i)) {
        int end = source.indexOf("\"\"\"", i + 3);
        end = end < 0 ? source.length() : end + 3;
        out.append("\"\"\"");
        for (int k = i + 3; k < end - 3; k++) {
          out.append(source.charAt(k) == '\n' ? '\n' : ' ');
        }
        out.append("\"\"\"");
        i = end;
      } else if (c == '"' || c == '\'') {
        int j = i + 1;
        while (j < source.length() && source.charAt(j) != c && source.charAt(j) != '\n') {
          j += source.charAt(j) == '\\' ? 2 : 1;
        }
        j = Math.min(j + 1, source.length());
        out.append(c).append(" ".repeat(Math.max(0, j - i - 2))).append(c);
        i = j;
      } else if (source.startsWith("//", i)) {
        while (i < source.length() && source.charAt(i) != '\n') {
          out.append(' ');
          i++;
        }
      } else if (source.startsWith("/*", i)) {
        int end = source.indexOf("*/", i + 2);
        end = end < 0 ? source.length() : end + 2;
        for (int k = i; k < end; k++) {
          out.append(source.charAt(k) == '\n' ? '\n' : ' ');
        }
        i = end;
      } else {
        out.append(c);
        i++;
      }
    }
    return out.toString();
  }

  private static int lineOf(String code, int offset) {
    int line = 1;
    for (int k = 0; k < offset; k++) {
      if (code.charAt(k) == '\n') {
        line++;
      }
    }
    return line;
  }

  private static String lineText(String code, int line) {
    return code.split("\n", -1)[line - 1].strip();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "if (role == Role.ADMIN) {",
        "if (Role.OWNER != actual) {",
        "boolean owner = role.equals(Role.OWNER);",
        "boolean owner = Permissions.role().equals( Role.READER );",
        "if (Role.OWNER.equals(role)) {",
        "if (Objects.equals(role, Role.ADMIN)) {",
        "if (!Role.READER.allows(request.getMethod())) {",
        "Permissions.require(Role.OWNER, Role.ADMIN);",
        "Permissions.require(\n        Role.OWNER,\n        Role.ADMIN);",
        "Permissions\n    .require(Role.OWNER);",
        "if (EnumSet.of(Role.OWNER, Role.ADMIN).contains(role)) {",
        "return Set.of(\n    Role.OWNER, Role.ADMIN).contains(role);",
        "import static de.billery.saas.identity.Role.OWNER;"
      })
  void theScannerFindsARoleDecision(String sample) {
    String source = "class Sample {\n  void m() {\n    " + sample + "\n  }\n}\n";
    assertEquals(
        1,
        decisions("provisioning/Sample.java", source).size(),
        "one decision in: " + sample + " -> " + decisions("provisioning/Sample.java", source));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Role role = Role.valueOf(rs.getString(\"role\"));",
        ".param(\"role\", Role.OWNER.name())",
        "Map.of(\n    Role.OWNER, \"Inhaber\",\n    Role.READER, \"Leser\");",
        "Permissions.requireManage(role);",
        "Permissions.require(Capability.MANAGE_TEAM);",
        "if (role.has(Capability.EXPORT_GOBD)) {",
        "// if (role == Role.OWNER) was the old check",
        "/* Permissions.require(Role.OWNER); */",
        "/**\n   * Permissions.require(\n   *     Role.OWNER);\n   */",
        "String hint = \"role == Role.OWNER\";",
        "for (Role role : Role.values()) {}"
      })
  void theScannerLeavesRolesAsDataAlone(String sample) {
    String source = "class Sample {\n  void m() {\n    " + sample + "\n  }\n}\n";
    assertEquals(
        List.of(), decisions("provisioning/Sample.java", source), "no decision in: " + sample);
  }

  @Test
  void theLastOwnerRuleOfMemberServiceStaysAllowed() {
    String rule = "if (current == Role.OWNER && newRole != Role.OWNER && owners() < 2) {";
    String source = "class MemberService {\n  void m() {\n    " + rule + "\n  }\n}\n";
    assertEquals(List.of(), decisions("provisioning/MemberService.java", source));
    assertEquals(1, decisions("provisioning/Other.java", source).size(), "only in MemberService");
  }

  @Test
  void noSaasClassDecidesByRoleName() throws IOException {
    assertTrue(Files.isDirectory(SAAS), "run from backend/: " + SAAS.toAbsolutePath());
    List<String> offenders = new ArrayList<>();
    int files = 0;
    try (Stream<Path> sources = Files.walk(SAAS)) {
      for (Path path : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
        files++;
        String file = SAAS.relativize(path).toString().replace('\\', '/');
        if (DECIDERS.contains(file)) {
          continue;
        }
        String source = Files.readString(path, StandardCharsets.UTF_8);
        decisions(file, source).forEach(found -> offenders.add(file + ":" + found));
      }
    }
    assertTrue(files > 30, "the SaaS sources were found: " + files);
    assertTrue(
        offenders.isEmpty(),
        "role decisions outside Role and Permissions; ask for a capability instead:\n"
            + String.join("\n", offenders));
  }
}
