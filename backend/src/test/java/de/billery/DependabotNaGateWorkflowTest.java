package de.billery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The trusted workflow {@code .github/workflows/dependabot-test-first.yml} publishes the N/A
 * success of {@code billery/test-first} for verified dependency-only Dependabot pull requests (the
 * decision itself is tested in {@code frontend/src/ci/dependabotNaGate.spec.ts}). It runs
 * privileged, so its shape is pinned here: it starts only after the CI workflows or by a manual
 * dispatch, the dispatch guard really evaluates to "default branch only", it checks out only the
 * trusted default branch of this repository, never executes code or data of the pull request, wires
 * the pull request number, the event head and the token into the script for both triggers as {@code
 * main({ env, fetch })} of the script expects them, holds minimal permissions and a timeout, and
 * the CI documentation describes it.
 */
class DependabotNaGateWorkflowTest {

  private static final Path ROOT = Path.of("..");
  private static final Path WORKFLOW = ROOT.resolve(".github/workflows/dependabot-test-first.yml");
  private static final String SCRIPT = ".github/scripts/dependabot-na-gate.mjs";
  private static final String REPO = "billery-app/billery";
  private static final String HEAD = "a".repeat(40);
  private static final String TOKEN = "ghs_test-token";

  /** The CI workflows whose completion triggers an evaluation, by their {@code name:}. */
  private static final Set<String> CI_WORKFLOWS =
      Set.of(
          "Java CI with Maven",
          "Frontend CI",
          "E2E smoke",
          "Security scan",
          "PR SAST Scan",
          "Gitleaks Scan");

  private static Map<String, Object> load(Path file) throws Exception {
    assertTrue(Files.exists(file), file + " exists");
    Object doc = new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(file));
    assertTrue(doc instanceof Map, file + " is a YAML mapping");
    @SuppressWarnings("unchecked")
    Map<String, Object> map = (Map<String, Object>) doc;
    return map;
  }

  private static Map<String, Object> workflow() throws Exception {
    return load(WORKFLOW);
  }

  /** The {@code on:} block; YAML 1.1 reads the bare key {@code on} as boolean true. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> triggers(Map<String, Object> wf) {
    Object on =
        wf.containsKey("on") ? wf.get("on") : ((Map<Object, Object>) (Map<?, ?>) wf).get(true);
    assertTrue(on instanceof Map, "on: block");
    return (Map<String, Object>) on;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Map<String, Object>> jobs(Map<String, Object> wf) {
    Object jobs = wf.get("jobs");
    assertTrue(jobs instanceof Map && !((Map<?, ?>) jobs).isEmpty(), "jobs: block");
    return (Map<String, Map<String, Object>>) jobs;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> steps(Map<String, Object> job) {
    Object steps = job.get("steps");
    assertTrue(steps instanceof List && !((List<?>) steps).isEmpty(), "steps of a job");
    return (List<Map<String, Object>>) steps;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object value) {
    return value instanceof Map ? (Map<String, Object>) value : Map.of();
  }

  /** The expression contexts of a run in this repository, on the default branch {@code main}. */
  private static Map<String, Object> context(
      String event, String ref, String prInput, int runPr, String runHead) {
    Map<String, Object> repository =
        Map.of("full_name", REPO, "default_branch", "main", "fork", false);
    Map<String, Object> payload = new HashMap<>();
    payload.put("repository", repository);
    Map<String, Object> inputs = new HashMap<>();
    if ("workflow_run".equals(event)) {
      payload.put(
          "workflow_run",
          Map.ofEntries(
              Map.entry("event", "pull_request"),
              Map.entry("status", "completed"),
              Map.entry("conclusion", "success"),
              Map.entry("name", "Frontend CI"),
              Map.entry("path", ".github/workflows/frontend.yml"),
              Map.entry("head_sha", runHead),
              Map.entry("head_branch", "dependabot/npm_and_yarn/frontend/npm-minor-and-patch-1a2b"),
              Map.entry("head_repository", repository),
              Map.entry("repository", repository),
              Map.entry("actor", Map.of("login", "dependabot[bot]", "type", "Bot")),
              Map.entry("triggering_actor", Map.of("login", "dependabot[bot]", "type", "Bot")),
              Map.entry("pull_requests", List.of(Map.of("number", runPr)))));
    } else {
      inputs.put("pr", prInput);
      payload.put("inputs", Map.of("pr", prInput));
    }
    Map<String, Object> github = new HashMap<>();
    github.put("event_name", event);
    github.put("event", payload);
    github.put("ref", ref);
    github.put("ref_name", ref.replaceFirst("^refs/(heads|tags)/", ""));
    github.put("repository", REPO);
    github.put("repository_owner", "billery-app");
    github.put("actor", "workflow_dispatch".equals(event) ? "AnthBrun" : "dependabot[bot]");
    github.put("token", TOKEN);
    github.put("run_id", "4242");
    github.put("server_url", "https://github.com");
    github.put("api_url", "https://api.github.com");
    Map<String, Object> ctx = new HashMap<>();
    ctx.put("github", github);
    ctx.put("inputs", inputs);
    ctx.put("secrets", Map.of("GITHUB_TOKEN", TOKEN));
    ctx.put("env", Map.of());
    ctx.put("vars", Map.of());
    return ctx;
  }

  private static Map<String, Object> workflowRun() {
    return workflowRun(211, HEAD);
  }

  private static Map<String, Object> workflowRun(int pr, String head) {
    return context("workflow_run", "refs/heads/main", null, pr, head);
  }

  private static Map<String, Object> dispatch(String ref) {
    return dispatch(ref, "211");
  }

  private static Map<String, Object> dispatch(String ref, String pr) {
    return context("workflow_dispatch", ref, pr, 0, HEAD);
  }

  /** Does a job or step run under the given context ({@code if:} absent means yes)? */
  private static boolean runs(Map<String, Object> job, Map<String, Object> ctx) {
    Object condition = job.get("if");
    return condition == null || WorkflowExpression.condition(String.valueOf(condition), ctx);
  }

  @Test
  @SuppressWarnings("unchecked")
  void startsAfterTheCiWorkflowsOrByManualDispatchOnly() throws Exception {
    Map<String, Object> on = triggers(workflow());
    assertEquals(
        List.of("workflow_dispatch", "workflow_run"),
        on.keySet().stream().sorted().toList(),
        "no pull_request or pull_request_target trigger");
    Map<String, Object> run = (Map<String, Object>) on.get("workflow_run");
    assertEquals(CI_WORKFLOWS, new TreeSet<>((List<String>) run.get("workflows")));
    assertEquals(List.of("completed"), run.get("types"));
    assertFalse(run.containsKey("branches"), "a Dependabot head branch must not be filtered out");
    Map<String, Object> inputs = map(map(on.get("workflow_dispatch")).get("inputs"));
    assertTrue(inputs.containsKey("pr"), "dispatch input pr");
    assertEquals(true, map(inputs.get("pr")).get("required"), "dispatch input pr is required");
    assertTrue(realWorkflowNames().containsAll(CI_WORKFLOWS), "every trigger names a workflow");
  }

  /** The {@code name:} of every other workflow of this repository. */
  private static Set<String> realWorkflowNames() throws Exception {
    Set<String> names = new TreeSet<>();
    try (Stream<Path> files = Files.list(ROOT.resolve(".github/workflows"))) {
      for (Path file : files.filter(f -> f.toString().endsWith(".yml")).toList()) {
        if (!file.equals(WORKFLOW)) {
          names.add(String.valueOf(load(file).get("name")));
        }
      }
    }
    return names;
  }

  @Test
  void holdsMinimalPermissionsAndATimeout() throws Exception {
    Map<String, Object> wf = workflow();
    assertEquals(Map.of(), wf.get("permissions"), "no permission at workflow level");
    for (Map.Entry<String, Map<String, Object>> job : jobs(wf).entrySet()) {
      assertEquals(
          Map.of(
              "actions", "read", "contents", "read", "pull-requests", "read", "statuses", "write"),
          job.getValue().get("permissions"),
          "permissions of " + job.getKey());
      Object timeout = job.getValue().get("timeout-minutes");
      assertTrue(
          timeout instanceof Integer t && t > 0 && t <= 10, "timeout-minutes of " + job.getKey());
      assertEquals("ubuntu-latest", job.getValue().get("runs-on"), "runs-on of " + job.getKey());
    }
  }

  @Test
  void theJobGuardEvaluatesToDefaultBranchOnlyForADispatch() throws Exception {
    for (Map.Entry<String, Map<String, Object>> entry : jobs(workflow()).entrySet()) {
      Map<String, Object> job = entry.getValue();
      String name = entry.getKey() + " if: " + job.get("if");
      assertTrue(runs(job, dispatch("refs/heads/main")), "dispatch from main runs: " + name);
      assertTrue(runs(job, workflowRun()), "a completed CI run of a pull request runs: " + name);
      for (String other :
          List.of("refs/heads/feature/x", "refs/heads/main-copy", "refs/tags/main", "")) {
        assertFalse(runs(job, dispatch(other)), "dispatch from " + other + " is refused: " + name);
      }
    }
  }

  @Test
  void checksOutOnlyTheTrustedDefaultBranchOfThisRepository() throws Exception {
    int checkouts = 0;
    List<String> runs = new ArrayList<>();
    for (Map<String, Object> job : jobs(workflow()).values()) {
      for (Map<String, Object> step : steps(job)) {
        String uses = String.valueOf(step.get("uses"));
        assertFalse(
            step.containsKey("uses") && !uses.matches("[\\w.-]+/[\\w.-]+@[0-9a-f]{40}"),
            "action pinned to a commit: " + uses);
        if (step.get("run") instanceof String r) {
          runs.add(r);
        }
        if (!uses.startsWith("actions/checkout@")) {
          continue;
        }
        checkouts++;
        Map<String, Object> with = map(step.get("with"));
        assertEquals(false, with.get("persist-credentials"), "checkout keeps no token");
        for (Map<String, Object> ctx : List.of(workflowRun(), dispatch("refs/heads/main"))) {
          assertEquals(
              "main", WorkflowExpression.interpolate(String.valueOf(with.get("ref")), ctx), "ref");
          Object repository = with.get("repository");
          assertTrue(
              repository == null
                  || REPO.equals(WorkflowExpression.interpolate(String.valueOf(repository), ctx)),
              "checkout repository is this repository: " + repository);
        }
        for (Object value : with.values()) {
          String v = String.valueOf(value).toLowerCase(Locale.ROOT);
          assertFalse(
              v.contains("workflow_run") || v.contains("pull_request") || v.contains("inputs"),
              "no checkout input from the event: " + value);
        }
      }
    }
    assertEquals(1, checkouts, "one checkout of the trusted default branch");
    for (String r : runs) {
      assertFalse(r.contains("${{"), "no expression inside run:, only env: " + r);
      assertFalse(
          r.matches("(?s).*\\b(npm|npx|mvn|yarn|pnpm|cargo|git)\\b.*"), "no build or git: " + r);
    }
  }

  /** The job holding the step that starts the script, and that step's index in it. */
  private record Entry(Map<String, Object> job, int index) {
    Map<String, Object> step() {
      return steps(job).get(index);
    }

    /** The effective env of the step: workflow, job and step level. */
    Map<String, Object> env(Map<String, Object> wf) {
      Map<String, Object> env = new LinkedHashMap<>(map(wf.get("env")));
      env.putAll(map(job.get("env")));
      env.putAll(map(step().get("env")));
      return env;
    }
  }

  private static Entry entry(Map<String, Object> wf) {
    List<Entry> found = new ArrayList<>();
    for (Map<String, Object> job : jobs(wf).values()) {
      List<Map<String, Object>> steps = steps(job);
      for (int i = 0; i < steps.size(); i++) {
        if (("node " + SCRIPT).equals(String.valueOf(steps.get(i).get("run")).strip())) {
          found.add(new Entry(job, i));
        }
      }
    }
    assertEquals(1, found.size(), "exactly one step runs: node " + SCRIPT);
    return found.get(0);
  }

  private static String value(Map<String, Object> env, String key, Map<String, Object> ctx) {
    Object raw = env.get(key);
    return raw == null ? "" : WorkflowExpression.interpolate(String.valueOf(raw), ctx);
  }

  /**
   * Under the given trigger the job and the script step really execute, after the trusted checkout
   * in the same job, from the repository root and without swallowing a failure.
   */
  private static void assertExecutesAfterCheckout(Entry entry, Map<String, Object> ctx, String t) {
    assertTrue(runs(entry.job(), ctx), "the job of the script runs on " + t);
    Map<String, Object> step = entry.step();
    assertTrue(runs(step, ctx), "the script step runs on " + t + ", if: " + step.get("if"));
    assertFalse(step.containsKey("working-directory"), "the script runs from the checkout root");
    assertFalse(
        Boolean.TRUE.equals(step.get("continue-on-error")), "a failing script fails the run");
    List<Map<String, Object>> steps = steps(entry.job());
    int checkout = -1;
    for (int i = 0; i < steps.size(); i++) {
      if (String.valueOf(steps.get(i).get("uses")).startsWith("actions/checkout@")) {
        checkout = i;
      }
    }
    assertTrue(checkout >= 0, "the job of the script checks out the trusted code");
    assertTrue(checkout < entry.index(), "the checkout comes before the script on " + t);
    assertTrue(runs(steps.get(checkout), ctx), "the checkout runs on " + t);
  }

  @Test
  void wiresPullRequestHeadAndTokenIntoTheScriptForEachTrigger() throws Exception {
    Map<String, Object> wf = workflow();
    Entry entry = entry(wf);
    Map<String, Object> env = entry.env(wf);
    for (String reserved : List.of("GITHUB_REF", "GITHUB_EVENT_NAME", "GITHUB_REPOSITORY")) {
      assertFalse(env.containsKey(reserved), reserved + " comes from the runner, not env:");
    }
    // Several pull requests and heads per trigger: a hardcoded value cannot pass.
    for (Object[] run : new Object[][] {{211, HEAD}, {307, "e".repeat(40)}, {9, "0f".repeat(20)}}) {
      Map<String, Object> ctx = workflowRun((Integer) run[0], (String) run[1]);
      String t = "workflow_run of #" + run[0];
      assertExecutesAfterCheckout(entry, ctx, t);
      assertEquals(String.valueOf(run[0]), value(env, "PR_NUMBER", ctx), "PR_NUMBER of " + t);
      assertEquals(run[1], value(env, "HEAD_SHA", ctx), "HEAD_SHA is the head of the " + t);
      assertEquals(TOKEN, value(env, "GITHUB_TOKEN", ctx), "GITHUB_TOKEN of " + t);
    }
    for (String pr : List.of("211", "512", "88")) {
      Map<String, Object> ctx = dispatch("refs/heads/main", pr);
      String t = "dispatch of #" + pr;
      assertExecutesAfterCheckout(entry, ctx, t);
      assertEquals(pr, value(env, "PR_NUMBER", ctx), "PR_NUMBER of a " + t + " (input pr)");
      assertEquals("", value(env, "HEAD_SHA", ctx), "a " + t + " names no head of its own");
      assertEquals(TOKEN, value(env, "GITHUB_TOKEN", ctx), "GITHUB_TOKEN of a " + t);
    }
  }

  @Test
  void theCiDocumentationDescribesTheGateAndItsLiveVerification() throws Exception {
    String ci = Files.readString(ROOT.resolve("docs/operations/ci.md"));
    assertTrue(ci.contains("dependabot-test-first.yml"), "ci.md names the workflow");
    assertTrue(ci.contains(SCRIPT), "ci.md names the script");
    assertTrue(ci.contains("N/A"), "ci.md explains the N/A status");
    assertTrue(
        ci.toLowerCase(Locale.ROOT).contains("live verification"),
        "ci.md says how to verify the gate live after deployment");
  }
}
