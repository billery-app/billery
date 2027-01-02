package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The optional, self-hosted ntfy of the SaaS deploy kit for real: a private copy of the kit (see
 * {@link NtfyKit}), its ntfy service started in Docker, the kit's own {@code setup-ntfy.sh} run
 * twice, and the application delivering {@code POST /api/feedback} through the real {@code
 * SaasFeedbackSender}. The whole class shares one time limit of about a minute.
 *
 * <p>Contract of the kit: {@code docker compose --profile ntfy} starts the service {@code ntfy} on
 * {@code 127.0.0.1:${NTFY_PORT}} with the container name {@code ${NTFY_CONTAINER_NAME}}; {@code
 * setup-ntfy.sh} (no arguments, no input, touches no other container) creates the backend user
 * (write-only on the feedback topic), its token and the operator's reader, and writes {@code
 * BILLERY_SAAS_FEEDBACK_NTFY=http://ntfy[:port]/<topic>}, {@code
 * BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST=ntfy}, {@code BILLERY_SAAS_FEEDBACK_NTFY_TOKEN}, {@code
 * NTFY_WRITER_USER}, {@code NTFY_READER_USER} and {@code NTFY_READER_PASSWORD} into {@code .env};
 * {@code ntfy user list} in the container lists both users. Secrets are those {@code .env} values
 * whose key contains {@code NTFY} and {@code TOKEN} or {@code PASSWORD}.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class SaasNtfyKitTest extends SaasApiTestBase {
  private static final Path SETUP = NtfyKit.SOURCE.resolve("setup-ntfy.sh");
  private static final String TOKEN = "BILLERY_SAAS_FEEDBACK_NTFY_TOKEN";
  private static final String URL = "BILLERY_SAAS_FEEDBACK_NTFY";
  private static final List<String> USERS = List.of("NTFY_WRITER_USER", "NTFY_READER_USER");
  private static NtfyKit kit;
  private static String problem;
  private static final List<NtfyKit.Run> SETUP_RUNS = new ArrayList<>();
  private static final List<Probe> PROBES = new ArrayList<>();
  private static ProcessArguments arguments;

  /** The state after one setup run, probed with the credentials of the first run. */
  record Probe(String mode, Map<String, String> env, String users, int write, int read) {}

  /** Nothing is asserted here: each test first asserts that the script exists and ran. */
  @BeforeAll
  @Timeout(value = 50, unit = TimeUnit.SECONDS)
  static void startNtfy() {
    if (!Files.isRegularFile(SETUP)) {
      return;
    }
    try {
      kit = NtfyKit.copy("kit", Map.of(), Instant.now().plusSeconds(60), true);
      NtfyKit.Run up = kit.up(false);
      if (up.exit() != 0) {
        problem = "docker compose --profile ntfy up: " + up.all();
        return;
      }
      try (ProcessArguments sampler = new ProcessArguments()) {
        arguments = sampler;
        for (int i = 0; i < 2; i++) {
          NtfyKit.Run run = kit.setup();
          SETUP_RUNS.add(run);
          if (run.exit() != 0) {
            return;
          }
          PROBES.add(probe(PROBES.isEmpty() ? kit.env() : PROBES.getFirst().env()));
        }
      }
    } catch (IOException | InterruptedException | RuntimeException failed) {
      problem = "starting the kit's ntfy: " + failed;
    }
  }

  /** The mode of {@code .env}, the users in ntfy and writing and reading with {@code first}. */
  private static Probe probe(Map<String, String> first) throws IOException, InterruptedException {
    String topic = "/" + topicOf(first.get(URL));
    String mode =
        PosixFilePermissions.toString(Files.getPosixFilePermissions(kit.dir.resolve(".env")));
    NtfyKit.Run users =
        kit.run(
            Duration.ofSeconds(15),
            List.of("docker", "exec", kit.container, "ntfy", "user", "list"));
    int write = kit.http("POST", topic, NtfyKit.bearer(first.get(TOKEN)), "probe").status();
    int read = kit.http("GET", topic + "/json?poll=1", reader(first), null).status();
    return new Probe(mode, kit.env(), users.all(), write, read);
  }

  @DynamicPropertySource
  static void ntfyDestination(DynamicPropertyRegistry registry) {
    registry.add(
        "billery.saas-feedback.ntfy",
        () ->
            PROBES.isEmpty()
                ? ""
                : "http://127.0.0.1:" + kit.port + "/" + topicOf(PROBES.getLast().env().get(URL)));
    registry.add(
        "billery.saas-feedback.ntfy-token",
        () -> PROBES.isEmpty() ? "" : PROBES.getLast().env().getOrDefault(TOKEN, ""));
  }

  @AfterAll
  static void stopNtfy() throws Exception {
    if (kit != null) {
      kit.close();
    }
  }

  /** The topic of a feedback URL; empty for a missing or malformed one. */
  private static String topicOf(String url) {
    try {
      String path = URI.create(url).getPath();
      return path == null || path.isEmpty() ? "" : path.substring(1);
    } catch (IllegalArgumentException | NullPointerException malformed) {
      return "";
    }
  }

  /** Asserts that the setup script exists, ran twice without error and configured the topic. */
  private static Map<String, String> ready() {
    assertTrue(Files.isRegularFile(SETUP), "deploy/saas/setup-ntfy.sh sets up ntfy");
    assertNull(problem, problem);
    assertEquals(2, SETUP_RUNS.size(), "two setup runs");
    for (NtfyKit.Run run : SETUP_RUNS) {
      assertEquals(0, run.exit(), "setup-ntfy.sh: " + run.all());
    }
    Map<String, String> env = PROBES.getLast().env();
    String url = env.getOrDefault(URL, "");
    assertTrue(url.matches("http://ntfy(:\\d+)?/[A-Za-z0-9_-]+"), URL + " = " + url);
    assertEquals("ntfy", env.get("BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST"));
    for (String key : List.of(TOKEN, "NTFY_READER_USER", "NTFY_READER_PASSWORD")) {
      assertFalse(env.getOrDefault(key, "").isEmpty(), key + " in .env");
    }
    return env;
  }

  private static String reader(Map<String, String> env) {
    return NtfyKit.basic(env.get("NTFY_READER_USER"), env.get("NTFY_READER_PASSWORD"));
  }

  @Test
  void feedbackReachesTheOperatorsReaderThroughTheRealSender() throws Exception {
    Map<String, String> env = ready();
    String topic = topicOf(env.get(URL));
    String owner = token(idpA, "ntfy-owner", "ntfy-owner@example.org");
    int tenant = signUp(owner, "Ntfy");
    String marker = "ntfy-delivery-" + NtfyKit.hex(8);
    Reply sent = post("/api/feedback", owner, tenant, "{\"message\":\"" + marker + "\"}");
    assertEquals(204, sent.status(), sent.body());
    NtfyKit.Answer poll = kit.http("GET", "/" + topic + "/json?poll=1", reader(env), null);
    assertEquals(200, poll.status(), poll.body());
    List<JsonNode> received = new ArrayList<>();
    for (String line : poll.body().split("\n")) {
      if (!line.isBlank()) {
        JsonNode message = JSON.readTree(line);
        if (message.path("message").asText().contains(marker)) {
          received.add(message);
        }
      }
    }
    assertEquals(1, received.size(), "the reader receives the message once: " + poll.body());
    assertEquals("Billery SaaS feedback", received.getFirst().path("title").asText());
    assertTrue(received.getFirst().path("message").asText().endsWith("\n\n" + marker));
  }

  @Test
  void accessIsDeniedByDefaultAndLimitedPerUser() throws Exception {
    Map<String, String> env = ready();
    String topic = "/" + topicOf(env.get(URL));
    String writer = NtfyKit.bearer(env.get(TOKEN));
    String other = "/billery-other-" + NtfyKit.hex(6);
    // positive controls: the token writes to the topic, the reader reads it
    assertEquals(200, kit.http("POST", topic, writer, "control").status(), "write with token");
    assertEquals(200, kit.http("GET", topic + "/json?poll=1", reader(env), null).status());
    Map<String, NtfyKit.Answer> denied = new TreeMap<>();
    denied.put("anonymous read", kit.http("GET", topic + "/json?poll=1", null, null));
    denied.put("anonymous write", kit.http("POST", topic, null, "anonymous"));
    denied.put("read with the write token", kit.http("GET", topic + "/json?poll=1", writer, null));
    denied.put("write token on another topic", kit.http("POST", other, writer, "elsewhere"));
    denied.put("write as the reader", kit.http("POST", topic, reader(env), "reader"));
    denied.forEach((what, answer) -> assertEquals(403, answer.status(), what + ": " + answer));
  }

  @Test
  void everySetupRunLeavesAWorkingPrivateConfiguration() {
    ready();
    assertEquals(2, PROBES.size(), "a probe after each setup run");
    for (int i = 0; i < PROBES.size(); i++) {
      Probe probe = PROBES.get(i);
      String run = " after run " + (i + 1);
      assertEquals("rw-------", probe.mode(), ".env mode 600" + run);
      for (String key : USERS) {
        String name = probe.env().getOrDefault(key, "");
        assertFalse(name.isEmpty(), key + " in .env" + run);
        assertTrue(
            probe.users().contains("user " + name + " "),
            key + " in ntfy" + run + ": " + probe.users());
      }
      assertEquals(200, probe.write(), "the write token of run 1 publishes" + run);
      assertEquals(200, probe.read(), "the reader login of run 1 reads" + run);
    }
  }

  @Test
  void setupIsIdempotentAndNeverShowsSecrets() throws Exception {
    Map<String, String> env = ready();
    Map<String, String> first = secrets(PROBES.getFirst().env());
    assertTrue(
        first.containsKey(TOKEN) && first.containsKey("NTFY_READER_PASSWORD"),
        "secrets in .env: " + first.keySet());
    assertEquals(first.keySet(), secrets(env).keySet(), "the same secrets after the second run");
    assertTrue(first.equals(secrets(env)), "the second run keeps every credential");
    NtfyKit.Run logs =
        kit.run(Duration.ofSeconds(15), List.of("docker", "logs", "--timestamps", kit.container));
    assertEquals(0, logs.exit(), logs.err());
    NtfyKit.Run inspect =
        kit.run(
            Duration.ofSeconds(15),
            List.of(
                "docker", "inspect", "--format", "{{json .Path}} {{json .Args}}", kit.container));
    assertEquals(0, inspect.exit(), inspect.err());
    assertFalse(arguments.seen.isEmpty(), "process arguments were sampled");
    List<String> kitFiles = new ArrayList<>();
    try (Stream<Path> files = Files.walk(kit.dir)) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        if (!".env".equals(file.getFileName().toString())) {
          kitFiles.add(Files.readString(file));
        }
      }
    }
    for (Map.Entry<String, String> secret : first.entrySet()) {
      String value = secret.getValue();
      String key = secret.getKey();
      for (int i = 0; i < SETUP_RUNS.size(); i++) {
        assertFalse(SETUP_RUNS.get(i).out().contains(value), key + " in stdout of run " + (i + 1));
        assertFalse(SETUP_RUNS.get(i).err().contains(value), key + " in stderr of run " + (i + 1));
      }
      assertFalse(logs.all().contains(value), key + " in the container logs");
      assertFalse(inspect.out().contains(value), key + " in the container's arguments");
      assertTrue(
          arguments.seen.stream().noneMatch(line -> line.contains(value)),
          key + " in the arguments of a process");
      assertTrue(kitFiles.stream().noneMatch(text -> text.contains(value)), key + " outside .env");
    }
  }

  private static Map<String, String> secrets(Map<String, String> env) {
    Map<String, String> secrets = new TreeMap<>();
    env.forEach(
        (key, value) -> {
          if (key.contains("NTFY")
              && (key.contains("TOKEN") || key.contains("PASSWORD"))
              && !value.isEmpty()) {
            secrets.put(key, value);
          }
        });
    return secrets;
  }
}
