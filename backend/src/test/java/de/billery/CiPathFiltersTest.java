package de.billery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The path filters of {@code .github/workflows/maven.yml} choose the expensive jobs of a pull
 * request (PostgreSQL, KoSIT / veraPDF). They name packages, so a moved package silently stops a
 * job (Prüfbericht F8: {@code data/Database…}, {@code xmlgenerator/} and {@code service/} had
 * moved). Each case is a real file and the jobs a change of it must start; the file must exist, so
 * a later move fails here instead of in a skipped job.
 *
 * <p>The Gitleaks workflow is checked structurally as well: it must scan only the history reachable
 * from the checked-out commit, so a pull request is not failed by a secret on an unrelated unmerged
 * branch, while keeping its triggers and the full-history checkout.
 */
class CiPathFiltersTest {

  private static final Path ROOT = Path.of("..");

  /** relevant (build), postgres, xrechnung, in the order of the workflow. */
  private static List<Pattern> filters() throws Exception {
    String yml = Files.readString(ROOT.resolve(".github/workflows/maven.yml"));
    Matcher src = Pattern.compile("src='([^']+)'").matcher(yml);
    assertTrue(src.find(), "src= in maven.yml");
    List<Pattern> out = new ArrayList<>();
    Matcher grep = Pattern.compile("grep -qE (['\"])(.+?)\\1 <<<").matcher(yml);
    while (grep.find()) {
      out.add(Pattern.compile(grep.group(2).replace("$src", src.group(1))));
    }
    assertEquals(3, out.size(), "three path filters");
    return out;
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "backend/src/main/java/de/billery/db/DatabaseMigration.java, true, true, false",
    "backend/src/main/java/de/billery/db/SchemaMigrator.java, true, true, false",
    "backend/src/main/java/de/billery/db/DatabaseInitializer.java, true, true, false",
    "backend/src/main/java/de/billery/config/DbConfig.java, true, true, false",
    "backend/src/main/resources/scheme-h2.sql, true, true, false",
    "backend/src/main/java/de/billery/einvoice/XRechnungGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/einvoice/CiiGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/einvoice/EInvoiceService.java, true, false, true",
    "backend/src/main/java/de/billery/document/DocumentPdfService.java, true, false, true",
    "backend/src/main/java/de/billery/tax/VatCalculator.java, true, false, true",
    "backend/src/main/java/de/billery/pdf/TemplateBasedPdfGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/data/Invoice.java, true, false, true",
    "backend/src/main/java/de/billery/api/controller/CustomerController.java, true, false, false",
    "frontend/src/views/InvoicesView.vue, false, false, false"
  })
  void aChangeStartsTheJobsItConcerns(
      String file, boolean build, boolean postgres, boolean xrechnung) throws Exception {
    assertTrue(Files.exists(ROOT.resolve(file)), file + " exists (moved? update the case)");
    List<Pattern> f = filters();
    assertEquals(build, f.get(0).matcher(file).find(), "build: " + file);
    assertEquals(postgres, f.get(1).matcher(file).find(), "postgres: " + file);
    assertEquals(xrechnung, f.get(2).matcher(file).find(), "xrechnung: " + file);
  }

  /** The active scan command: history reachable from HEAD only, merged commits included. */
  static final String GITLEAKS_RUN =
      "gitleaks detect --verbose --redact --log-opts=\"--full-history HEAD\"";

  @SuppressWarnings("unchecked")
  private static Map<String, Object> gitleaksWorkflow() throws Exception {
    String yml = Files.readString(ROOT.resolve(".github/workflows/gitleaks.yml"));
    return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(yml);
  }

  /** The {@code on:} block; YAML 1.1 reads the bare key {@code on} as boolean true. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> triggers(Map<String, Object> wf) {
    Object on =
        wf.containsKey("on") ? wf.get("on") : ((Map<Object, Object>) (Map<?, ?>) wf).get(true);
    assertTrue(on instanceof Map, "on: block in gitleaks.yml");
    return (Map<String, Object>) on;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> scanSteps(Map<String, Object> wf) {
    Map<String, Object> jobs = (Map<String, Object>) wf.get("jobs");
    assertTrue(jobs != null && jobs.get("scan") instanceof Map, "job scan in gitleaks.yml");
    Object steps = ((Map<String, Object>) jobs.get("scan")).get("steps");
    assertTrue(steps instanceof List, "steps of job scan");
    return (List<Map<String, Object>>) steps;
  }

  @Test
  void gitleaksScansOnlyTheHistoryOfTheCheckedOutCommit() throws Exception {
    List<String> runs = new ArrayList<>();
    for (Map<String, Object> step : scanSteps(gitleaksWorkflow())) {
      Object run = step.get("run");
      if (run instanceof String r && r.contains("gitleaks detect")) {
        runs.add(r.strip());
      }
    }
    assertEquals(List.of(GITLEAKS_RUN), runs, "the one active gitleaks detect command");
  }

  @Test
  @SuppressWarnings("unchecked")
  void gitleaksChecksOutTheFullHistory() throws Exception {
    List<Object> depths = new ArrayList<>();
    for (Map<String, Object> step : scanSteps(gitleaksWorkflow())) {
      if (String.valueOf(step.get("uses")).startsWith("actions/checkout@")) {
        Object with = step.get("with");
        depths.add(with instanceof Map ? ((Map<String, Object>) with).get("fetch-depth") : null);
      }
    }
    assertEquals(List.of(0), depths, "one checkout with fetch-depth 0");
  }

  @Test
  @SuppressWarnings("unchecked")
  void gitleaksKeepsItsTriggers() throws Exception {
    Map<String, Object> on = triggers(gitleaksWorkflow());
    assertEquals(
        List.of("pull_request", "push", "schedule"), on.keySet().stream().sorted().toList());
    assertTrue(on.get("push") instanceof Map, "push: has filters");
    assertEquals(
        Map.of("branches", List.of("**/feature/**", "**/bug/**", "**/refactor/**")),
        on.get("push"),
        "push branch filters");
    assertNull(on.get("pull_request"), "pull_request without any filter");
    assertEquals(List.of(Map.of("cron", "37 4 * * 1")), on.get("schedule"), "weekly scan of main");
  }
}
