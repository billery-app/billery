package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * {@code check.sh} and the optional Compose profile {@code ntfy} of the SaaS deploy kit, each case
 * on its own private copy (see {@link NtfyKit}). A negative case sets the copy up completely,
 * proves that {@code check.sh} reports no ntfy FAIL and an ok for the container's state, introduces
 * exactly one fault, recreates the container (except for a stopped one) and expects the FAIL for
 * that fault (and, for a configuration fault, no other ntfy FAIL). {@code check.sh} always runs
 * with a {@code docker} wrapper that reports the containers of a real deployment as missing. The
 * whole class shares one time limit.
 */
@Timeout(value = 45, unit = TimeUnit.SECONDS)
class SaasNtfyCheckTest {
  private static final Path SETUP = NtfyKit.SOURCE.resolve("setup-ntfy.sh");
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String STATE =
      "(?i).*\\b(running|healthy|unhealthy|state|status|stopped|exited)\\b.*";
  private static Instant deadline;

  /** One deliberate fault, introduced after a correct setup. */
  interface Fault {
    void apply(NtfyKit kit) throws Exception;
  }

  @BeforeAll
  static void startTheClock() {
    deadline = Instant.now().plusSeconds(130);
  }

  @Test
  void theProfileIsOptionalAndNeedsNoNtfyVariable() throws Exception {
    try (NtfyKit plain = NtfyKit.copy("plain", Map.of(), deadline, false)) {
      assertTrue(plain.env().keySet().stream().noneMatch(k -> k.contains("NTFY")), "no ntfy key");
      NtfyKit.Run without = plain.compose(Duration.ofSeconds(20), "config", "--services");
      assertEquals(0, without.exit(), "docker compose config without ntfy: " + without.all());
      assertFalse(services(without).contains("ntfy"), "no ntfy without the profile: " + without);
      NtfyKit.Run with =
          plain.compose(Duration.ofSeconds(20), "--profile", "ntfy", "config", "--services");
      assertEquals(0, with.exit(), "docker compose --profile ntfy config: " + with.all());
      assertTrue(services(with).contains("ntfy"), "the profile ntfy adds ntfy: " + with);
    }
  }

  private static List<String> services(NtfyKit.Run run) {
    return run.out().lines().map(String::strip).toList();
  }

  @Test
  void checkFailsOnlyOnABindingBeyondLoopback() throws Exception {
    List<String> fails =
        failsAfter(
            "bind",
            true,
            kit -> {
              NtfyKit.Run config =
                  kit.compose(
                      Duration.ofSeconds(20), "--profile", "ntfy", "config", "--format", "json");
              assertEquals(0, config.exit(), config.err());
              int target = JSON.readTree(config.out()).at("/services/ntfy/ports/0/target").asInt();
              kit.override(
                  "services:\n  ntfy:\n    ports: !override\n      - \"0.0.0.0:"
                      + kit.port
                      + ":"
                      + target
                      + "\"\n");
            },
            kit -> {
              NtfyKit.Run port =
                  kit.run(Duration.ofSeconds(10), List.of("docker", "port", kit.container));
              assertTrue(
                  port.out().contains("0.0.0.0:" + kit.port), "the fault is in place: " + port);
            });
    assertFaultOnly(fails, ".*(127\\.0\\.0\\.1|0\\.0\\.0\\.0|loopback|public).*", "the binding");
  }

  @Test
  void checkFailsOnlyWithoutDenyAll() throws Exception {
    List<String> fails =
        failsAfter(
            "access",
            true,
            kit ->
                kit.override(
                    "services:\n  ntfy:\n    environment:\n"
                        + "      NTFY_AUTH_DEFAULT_ACCESS: read-write\n"),
            kit -> {
              String open = "/open-" + NtfyKit.hex(4);
              assertEquals(
                  200, kit.http("POST", open, null, "x").status(), "the fault is in place");
            });
    assertFaultOnly(fails, ".*deny-all.*", "the default access");
  }

  @Test
  void checkFailsOnlyOnAnInternalHostThatDoesNotMatch() throws Exception {
    List<String> fails =
        failsAfter(
            "host",
            true,
            kit -> kit.set("BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST", "ntfy-elsewhere"),
            kit ->
                assertEquals(
                    "ntfy-elsewhere",
                    kit.env().get("BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST"),
                    "the fault is in place"));
    assertFaultOnly(fails, ".*BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST.*", "the internal host");
  }

  @Test
  void checkFailsOnAStoppedContainer() throws Exception {
    List<String> fails =
        failsAfter(
            "state",
            false,
            kit -> {
              NtfyKit.Run stop =
                  kit.run(
                      Duration.ofSeconds(20), List.of("docker", "stop", "-t", "2", kit.container));
              assertEquals(0, stop.exit(), "docker stop: " + stop.all());
            },
            kit -> {
              NtfyKit.Run state =
                  kit.run(
                      Duration.ofSeconds(10),
                      List.of("docker", "inspect", "-f", "{{.State.Running}}", kit.container));
              assertEquals("false", state.out().strip(), "the fault is in place: " + state);
            });
    assertFalse(fails.isEmpty(), "check.sh fails on a stopped ntfy container");
    assertTrue(
        fails.stream().anyMatch(line -> line.matches(STATE)),
        "check.sh reports the state of the ntfy container: " + fails);
  }

  private static void assertFaultOnly(List<String> fails, String pattern, String fault) {
    assertFalse(fails.isEmpty(), "check.sh fails on " + fault);
    assertTrue(
        fails.stream().allMatch(line -> line.matches(pattern)),
        "check.sh fails on " + fault + " and nothing else about ntfy: " + fails);
  }

  /**
   * Sets up a fresh copy, asserts that {@code check.sh} passes its ntfy checks (the container
   * healthy, deny-all, loopback), introduces the fault, recreates the container if {@code
   * recreate}, verifies the fault and returns the ntfy FAIL lines.
   */
  private static List<String> failsAfter(String label, boolean recreate, Fault fault, Fault verify)
      throws Exception {
    assertTrue(Files.isRegularFile(SETUP), "deploy/saas/setup-ntfy.sh sets up ntfy");
    try (NtfyKit kit = NtfyKit.copy(label, Map.of(), deadline, true)) {
      NtfyKit.Run up = kit.up(false);
      assertEquals(0, up.exit(), "docker compose --profile ntfy up: " + up.all());
      NtfyKit.Run setup = kit.setup();
      assertEquals(0, setup.exit(), "setup-ntfy.sh: " + setup.all());
      List<String> control = ntfyLines(kit);
      assertFalse(control.isEmpty(), "check.sh checks ntfy");
      assertTrue(control.stream().noneMatch(l -> l.startsWith("FAIL")), "control: " + control);
      assertTrue(
          control.stream().anyMatch(l -> l.startsWith("ok") && l.contains("deny-all")),
          "" + control);
      assertTrue(
          control.stream().anyMatch(l -> l.startsWith("ok") && l.contains("127.0.0.1")),
          "" + control);
      assertTrue(
          control.stream().anyMatch(l -> l.startsWith("ok") && l.matches(STATE)),
          "check.sh reports the healthy container: " + control);
      fault.apply(kit);
      if (recreate) {
        NtfyKit.Run again = kit.up(true);
        assertEquals(0, again.exit(), "recreating ntfy: " + again.all());
      }
      verify.apply(kit);
      return ntfyLines(kit).stream().filter(l -> l.startsWith("FAIL")).toList();
    }
  }

  /**
   * The status lines of {@code check.sh} in an ntfy section or about ntfy; asserts that the wrapper
   * kept {@code check.sh} away from the containers of a real deployment.
   */
  private static List<String> ntfyLines(NtfyKit copy) throws Exception {
    NtfyKit.Run check = copy.run(Duration.ofSeconds(30), List.of("bash", "./check.sh"));
    assertTrue(check.exit() == 0 || check.exit() == 1, "check.sh ended: " + check.all());
    for (String name : NtfyKit.DEPLOYMENT) {
      assertTrue(copy.blocked().contains(name), "check.sh asked for " + name + " via the wrapper");
    }
    List<String> lines = new ArrayList<>();
    boolean inNtfy = false;
    for (String line : check.out().split("\n")) {
      if (line.startsWith("== ")) {
        inNtfy = line.toLowerCase().contains("ntfy");
      } else if (line.matches("(ok|FAIL|warn) .*")
          && (inNtfy || line.toLowerCase().contains("ntfy"))) {
        lines.add(line);
      }
    }
    return lines;
  }
}
