package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * {@code .github/workflows/saas-stack.yml} covers the optional ntfy of the SaaS deploy kit in its
 * existing jobs. No shell is parsed: each required command is the whole content of its own step,
 * and a step counts only if its {@code run} (stripped at the ends) equals the command exactly, its
 * {@code working-directory} is the expected one and it has no keys beyond {@code name}, {@code
 * run}, {@code working-directory} (plus {@code env} where stated). A workflow or job with {@code
 * defaults} or {@code env}, and a job with {@code if} or {@code continue-on-error}, counts no step
 * at all.
 */
class SaasNtfyWorkflowTest {
  private static final Path ROOT = Path.of("..");
  private static final String KIT = "deploy/saas";
  private static final String DIR = "working-directory: " + KIT;
  private static final Set<String> PLAIN = Set.of("name", "run", "working-directory");
  private static final Set<String> WITH_ENV = Set.of("name", "run", "working-directory", "env");
  private static final String SETUP = "./setup-ntfy.sh";
  private static final String UP =
      "docker compose -f docker-compose.yml -f ci/docker-compose.ci.yml --profile ntfy up -d"
          + " --wait --wait-timeout 300";
  private static final String CHECK = "BILLERY_TOKEN=\"$(ci/token.sh ci-alice)\" ./check.sh";
  private static final String FEEDBACK = "ci/feedback.sh";
  private static final String CONFIG =
      "docker compose -f deploy/saas/docker-compose.yml --profile ntfy config -q";
  private static final String PROXYLESS = "Validate the compose files without the proxy";

  /** What the compose file requires without any optional profile; no ntfy variable among them. */
  private static final Set<String> REQUIRED =
      Set.of(
          "BILLERY_VERSION",
          "BILLERY_SECURITY_ISSUERS",
          "BILLERY_SECURITY_AUDIENCE",
          "BILLERY_OIDC_CLIENT_ID",
          "POSTGRES_ADMIN_PASSWORD",
          "DB_MIGRATION_PASSWORD",
          "DB_PASSWORD",
          "BILLERY_FILES_SECRET");

  private static final String LINT =
      "shellcheck -S warning \\\n"
          + "  deploy/saas/*.sh deploy/saas/postgres/init/*.sh deploy/saas/ci/*.sh \\\n"
          + "  scripts/check-image-variant.sh scripts/check-trivyignore.sh\n";

  private static Map<?, ?> load(String yaml) {
    Object workflow = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
    return assertInstanceOf(Map.class, workflow, "a YAML mapping");
  }

  private static Map<?, ?> workflow() throws IOException {
    return load(Files.readString(ROOT.resolve(".github/workflows/saas-stack.yml")));
  }

  private static Map<?, ?> job(Map<?, ?> workflow, String name) {
    Map<?, ?> jobs = assertInstanceOf(Map.class, workflow.get("jobs"), "jobs");
    Object job = jobs.get(name);
    assertNotNull(job, "job " + name);
    return assertInstanceOf(Map.class, job, "job " + name);
  }

  /**
   * The steps of the job that can count at all; none when workflow or job may skip or alter them.
   */
  private static List<Map<?, ?>> steps(Map<?, ?> workflow, String name) {
    Map<?, ?> job = job(workflow, name);
    boolean altered =
        workflow.containsKey("defaults")
            || workflow.containsKey("env")
            || job.containsKey("defaults")
            || job.containsKey("env")
            || job.containsKey("if")
            || job.containsKey("continue-on-error");
    List<Map<?, ?>> steps = new ArrayList<>();
    if (!altered && job.get("steps") instanceof List<?> list) {
      for (Object step : list) {
        if (step instanceof Map<?, ?> map) {
          steps.add(map);
        }
      }
    }
    return steps;
  }

  /** Whether the step is exactly the command {@code run} in {@code directory} (null: none). */
  private static boolean counts(Map<?, ?> step, String run, String directory, Set<String> keys) {
    return keys.containsAll(step.keySet())
        && step.get("run") instanceof String text
        && text.strip().equals(run)
        && Objects.equals(step.get("working-directory"), directory);
  }

  /** The positions of the steps that count for {@code run}. */
  private static List<Integer> positions(
      List<Map<?, ?>> steps, String run, String directory, Set<String> keys) {
    List<Integer> positions = new ArrayList<>();
    for (int i = 0; i < steps.size(); i++) {
      if (counts(steps.get(i), run, directory, keys)) {
        positions.add(i);
      }
    }
    return positions;
  }

  /** The one position of {@code run} in the stack job, asserted to be exactly one. */
  private static int once(List<Map<?, ?>> steps, String run) {
    List<Integer> positions = positions(steps, run, KIT, PLAIN);
    assertEquals(1, positions.size(), "exactly one step of its own in deploy/saas runs: " + run);
    return positions.getFirst();
  }

  /** A workflow with one job {@code j} whose only step has the given extra keys and run text. */
  private static String inline(String top, String job, String step, String run) {
    StringBuilder yaml = new StringBuilder("on: push\n").append(top).append("jobs:\n  j:\n");
    yaml.append("    runs-on: x\n");
    job.lines().forEach(line -> yaml.append("    ").append(line).append('\n'));
    yaml.append("    steps:\n      - name: step\n");
    step.lines().forEach(line -> yaml.append("        ").append(line).append('\n'));
    yaml.append("        run: |\n");
    run.lines().forEach(line -> yaml.append("          ").append(line).append('\n'));
    return yaml.toString();
  }

  private static int count(String top, String job, String step, String run) {
    return positions(steps(load(inline(top, job, step, run)), "j"), SETUP, KIT, PLAIN).size();
  }

  @Test
  void onlyAStepThatIsExactlyTheCommandCounts() {
    Map<String, String> none = new LinkedHashMap<>();
    none.put("echo", "echo ./setup-ntfy.sh");
    none.put("or true", "./setup-ntfy.sh || true");
    none.put("true or, newline", "true ||\n./setup-ntfy.sh");
    none.put("printf over lines", "printf '%s\\n' '\n./setup-ntfy.sh\n'");
    none.put("heredoc", "cat <<'END-TEXT'\n./setup-ntfy.sh\nEND-TEXT");
    none.put("if false", "if false; then\n  ./setup-ntfy.sh\nfi");
    none.put("comment", "# ./setup-ntfy.sh");
    List<Executable> checks = new ArrayList<>();
    none.forEach((name, run) -> checks.add(() -> assertEquals(0, count("", "", DIR, run), name)));
    Map<String, String[]> keys = new LinkedHashMap<>();
    keys.put("continue-on-error", new String[] {"", "", DIR + "\ncontinue-on-error: true"});
    keys.put("step if", new String[] {"", "", DIR + "\nif: always()"});
    keys.put("shell", new String[] {"", "", DIR + "\nshell: sh {0}"});
    keys.put("wrong working-directory", new String[] {"", "", "working-directory: deploy"});
    keys.put("no working-directory", new String[] {"", "", ""});
    keys.put("job if", new String[] {"", "if: false", DIR});
    keys.put("job continue-on-error", new String[] {"", "continue-on-error: true", DIR});
    keys.put("job defaults", new String[] {"", "defaults:\n  run:\n    shell: sh {0}", DIR});
    keys.put("job env", new String[] {"", "env:\n  X: y", DIR});
    keys.put("workflow env", new String[] {"env:\n  X: y\n", "", DIR});
    keys.put("workflow defaults", new String[] {"defaults:\n  run:\n    shell: sh {0}\n", "", DIR});
    keys.forEach(
        (name, parts) ->
            checks.add(() -> assertEquals(0, count(parts[0], parts[1], parts[2], SETUP), name)));
    checks.add(() -> assertEquals(1, count("", "", DIR, SETUP), "plain"));
    assertAll(checks);
  }

  @Test
  void theStackJobSetsUpNtfyStartsTheProfileChecksAndDelivers() throws IOException {
    List<Map<?, ?>> steps = steps(workflow(), "stack");
    assertTrue(!steps.isEmpty(), "the stack job has steps and nothing that skips or alters them");
    int setup = once(steps, SETUP);
    int up = once(steps, UP);
    int check = once(steps, CHECK);
    int feedback = once(steps, FEEDBACK);
    assertTrue(setup < up, "setup-ntfy.sh runs before the start with --profile ntfy");
    assertTrue(up < check, "check.sh with an access token runs after the start");
    assertTrue(check < feedback, "ci/feedback.sh runs after check.sh");
  }

  /**
   * How many steps validate the profile {@code ntfy} with exactly the {@link #REQUIRED} variables.
   */
  private static long validations(List<Map<?, ?>> steps) {
    return positions(steps, CONFIG, null, WITH_ENV).stream()
        .filter(position -> hasOnlyRequired(steps.get(position)))
        .count();
  }

  /** Whether the step's {@code env} has exactly the {@link #REQUIRED} keys. */
  private static boolean hasOnlyRequired(Map<?, ?> step) {
    return step.get("env") instanceof Map<?, ?> env && env.keySet().equals(REQUIRED);
  }

  /** The kit job's two validation steps, both with the required variables and {@code extra}. */
  private static List<Map<?, ?>> kitSteps(String... extra) {
    Map<String, String> env = new LinkedHashMap<>();
    REQUIRED.forEach(key -> env.put(key, "placeholder"));
    List.of(extra).forEach(key -> env.put(key, "1"));
    return List.of(
        Map.of("name", PROXYLESS, "env", env, "run", "docker compose config -q"),
        Map.of("name", "ntfy", "env", env, "run", CONFIG));
  }

  @Test
  void aValidationWithAnNtfyVariableDoesNotCount() {
    assertEquals(1, validations(kitSteps()), "only the required variables");
    for (String extra :
        List.of("NTFY_PORT", "BILLERY_SAAS_FEEDBACK_NTFY", "COMPOSE_PROFILES", "BILLERY_DOMAIN")) {
      List<Map<?, ?>> both = kitSteps(extra);
      assertEquals(0, validations(both), extra + " in both steps");
      assertFalse(hasOnlyRequired(both.getFirst()), extra + " in the step without the proxy");
    }
  }

  @Test
  void theKitJobValidatesTheProfileWithoutNtfyVariables() throws IOException {
    List<Map<?, ?>> steps = steps(workflow(), "kit");
    assertTrue(!steps.isEmpty(), "the kit job has steps and nothing that skips or alters them");
    List<Map<?, ?>> proxyless = new ArrayList<>();
    for (Map<?, ?> step : steps) {
      if (PROXYLESS.equals(step.get("name"))) {
        proxyless.add(step);
      }
    }
    assertEquals(1, proxyless.size(), "the step \"" + PROXYLESS + "\"");
    assertTrue(
        hasOnlyRequired(proxyless.getFirst()),
        "\"" + PROXYLESS + "\" sets exactly the required variables");
    assertEquals(
        1,
        positions(steps, CONFIG, null, WITH_ENV).size(),
        "exactly one step of its own: " + CONFIG);
    assertEquals(1, validations(steps), "it sets exactly the required variables");
  }

  @Test
  void theKitJobLintsTheNewScriptsWithTheUnchangedStep() throws IOException {
    List<Map<?, ?>> steps = steps(workflow(), "kit");
    List<Integer> lint = positions(steps, LINT.strip(), null, Set.of("name", "run"));
    assertEquals(1, lint.size(), "exactly one unchanged shellcheck step");
    assertEquals(LINT, steps.get(lint.getFirst()).get("run"), "the full text of the step");
    for (String script : List.of("deploy/saas/setup-ntfy.sh", "deploy/saas/ci/feedback.sh")) {
      Path file = ROOT.resolve(script);
      assertTrue(Files.isRegularFile(file), script + " exists");
      assertTrue(Files.isExecutable(file), script + " is executable");
    }
  }
}
