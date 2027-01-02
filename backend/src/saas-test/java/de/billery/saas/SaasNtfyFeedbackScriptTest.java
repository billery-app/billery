package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The delivery check of the SaaS CI ({@code deploy/saas/ci/feedback.sh}, called by the stack job of
 * {@code saas-stack.yml}) executed for real: from a private copy of the kit (see {@link NtfyKit})
 * whose ntfy runs in Docker and was set up by the kit's {@code setup-ntfy.sh}, against this test
 * application, which delivers through the real {@code SaasFeedbackSender}.
 *
 * <p>Contract of the script: it sends {@code POST /api/feedback} with a unique marker and expects
 * 204, reads exactly that message as the operator's reader and expects 403 for an anonymous read
 * and for a read with the backend's write token; otherwise it exits non-zero. {@code BASE_URL},
 * {@code BILLERY_TOKEN} and {@code BILLERY_TENANT} name the application, the access token and the
 * tenant (defaults: the CI stack); topic, port and ntfy credentials come from the kit's {@code
 * .env}. Each fault below is introduced alone on a working setup and then taken back.
 *
 * <p>The script reaches the application only through a {@link RecordingProxy} given as {@code
 * BASE_URL}, so the test knows the one {@code POST /api/feedback} the script sent and can make the
 * application seem not to deliver (204 without forwarding) or to fail after delivering (503).
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class SaasNtfyFeedbackScriptTest extends SaasApiTestBase {
  private static final Path SETUP = NtfyKit.SOURCE.resolve("setup-ntfy.sh");
  private static final Path SCRIPT = NtfyKit.SOURCE.resolve("ci/feedback.sh");
  private static final String URL = "BILLERY_SAAS_FEEDBACK_NTFY";
  private static final String TOKEN = "BILLERY_SAAS_FEEDBACK_NTFY_TOKEN";
  private static final String READER_KEY = "NTFY_READER_PASSWORD";
  private static NtfyKit kit;
  private static RecordingProxy proxy;
  private static String problem = "setup-ntfy.sh did not run";
  private static Map<String, String> env = Map.of();

  /** One fault of the ntfy access, with the command that takes it back. */
  interface Change {
    void apply() throws Exception;
  }

  /** Nothing is asserted here: the test first asserts that both scripts exist and setup ran. */
  @BeforeAll
  @Timeout(value = 50, unit = TimeUnit.SECONDS)
  static void startNtfy() {
    if (!Files.isRegularFile(SETUP) || !Files.isRegularFile(SCRIPT)) {
      return;
    }
    try {
      kit = NtfyKit.copy("script", Map.of(), Instant.now().plusSeconds(400), true);
      NtfyKit.Run up = kit.up(false);
      NtfyKit.Run setup = up.exit() == 0 ? kit.setup() : up;
      problem = setup.exit() == 0 ? null : "starting and setting up ntfy: " + setup.all();
      env = kit.env();
    } catch (IOException | InterruptedException | RuntimeException failed) {
      problem = "starting the kit's ntfy: " + failed;
    }
  }

  @DynamicPropertySource
  static void ntfyDestination(DynamicPropertyRegistry registry) {
    registry.add(
        "billery.saas-feedback.ntfy",
        () -> env.containsKey(URL) ? "http://127.0.0.1:" + kit.port + "/" + topic() : "");
    registry.add("billery.saas-feedback.ntfy-token", () -> env.getOrDefault(TOKEN, ""));
  }

  @AfterAll
  static void stopNtfy() throws Exception {
    if (proxy != null) {
      proxy.close();
    }
    if (kit != null) {
      kit.close();
    }
  }

  private static String topic() {
    try {
      String path = URI.create(env.getOrDefault(URL, "")).getPath();
      return path == null || path.length() < 2 ? "" : path.substring(1);
    } catch (IllegalArgumentException malformed) {
      return "";
    }
  }

  /**
   * Runs the kit copy's script as a new user of a new company, through the recording proxy in the
   * given mode; nothing else is passed to it.
   */
  private NtfyKit.Run script(String label, RecordingProxy.Mode mode) throws Exception {
    if (proxy == null) {
      proxy = new RecordingProxy("http://localhost:" + port);
    }
    proxy.reset(mode);
    String subject = "ntfy-script-" + label + "-" + NtfyKit.hex(4);
    String owner = token(idpA, subject, subject + "@example.org");
    int tenant = signUp(owner, "Ntfy " + label);
    return kit.run(
        Duration.ofSeconds(45),
        List.of("bash", "./ci/feedback.sh"),
        Map.of(
            "BASE_URL",
            proxy.base(),
            "BILLERY_TOKEN",
            owner,
            "BILLERY_TENANT",
            Integer.toString(tenant)));
  }

  /** {@code ntfy access …} inside the copy's container (no secret in the arguments). */
  private static void access(String... arguments) throws Exception {
    List<String> command =
        new ArrayList<>(List.of("docker", "exec", kit.container, "ntfy", "access"));
    command.addAll(List.of(arguments));
    NtfyKit.Run run = kit.run(Duration.ofSeconds(15), command);
    assertEquals(0, run.exit(), String.join(" ", command) + ": " + run.all());
  }

  private static int anonymousRead() throws Exception {
    return kit.http("GET", "/" + topic() + "/json?poll=1", null, null).status();
  }

  private static int writerRead() throws Exception {
    String writer = NtfyKit.bearer(env.get(TOKEN));
    return kit.http("GET", "/" + topic() + "/json?poll=1", writer, null).status();
  }

  private static int readerRead() throws Exception {
    Map<String, String> now = kit.env();
    String reader = NtfyKit.basic(now.get("NTFY_READER_USER"), now.get(READER_KEY));
    return kit.http("GET", "/" + topic() + "/json?poll=1", reader, null).status();
  }

  /** Introduces one fault, proves it is in place, expects the script to fail, takes it back. */
  private void assertFailsOn(String fault, Change apply, Change undo, Change inPlace)
      throws Exception {
    apply.apply();
    try {
      inPlace.apply();
      assertFailed(fault, script(fault.replace(' ', '-'), RecordingProxy.Mode.FORWARD));
    } finally {
      undo.apply();
    }
  }

  /** The topic's messages as the operator's reader sees them, by id, oldest first. */
  private static Map<String, String> messages() throws Exception {
    Map<String, String> now = kit.env();
    String reader = NtfyKit.basic(now.get("NTFY_READER_USER"), now.get(READER_KEY));
    NtfyKit.Answer answer = kit.http("GET", "/" + topic() + "/json?poll=1&since=all", reader, null);
    assertEquals(200, answer.status(), "the reader lists the topic: " + answer.body());
    Map<String, String> messages = new LinkedHashMap<>();
    for (String line : answer.body().split("\n")) {
      JsonNode event = line.isBlank() ? null : JSON.readTree(line);
      if (event != null && "message".equals(event.path("event").asText())) {
        messages.put(event.path("id").asText(), event.path("message").asText());
      }
    }
    return messages;
  }

  /** The messages of {@code after} whose id {@code before} does not have. */
  private static Map<String, String> added(Map<String, String> before, Map<String, String> after) {
    Map<String, String> added = new LinkedHashMap<>(after);
    added.keySet().removeAll(before.keySet());
    return added;
  }

  /** Both scripts exist, setup ran and the topic is configured. */
  private static void ready() {
    assertTrue(Files.isRegularFile(SCRIPT), "deploy/saas/ci/feedback.sh checks the delivery");
    assertTrue(Files.isRegularFile(SETUP), "deploy/saas/setup-ntfy.sh sets up ntfy");
    assertNull(problem, problem);
    assertTrue(topic().matches("[A-Za-z0-9_-]+"), URL + " = " + env.get(URL));
  }

  /** The one feedback POST the script sent through the proxy and the marker it carries. */
  private static String marker() throws IOException {
    List<RecordingProxy.Request> posts = proxy.feedbackPosts();
    assertEquals(1, posts.size(), "exactly one POST /api/feedback: " + proxy.requests());
    JsonNode body = JSON.readTree(posts.getFirst().body());
    String marker = body == null ? "" : body.path("message").asText("").strip();
    assertFalse(marker.isEmpty(), "the POST carries a marker: " + posts.getFirst().body());
    return marker;
  }

  /** Puts an older message, sent by the application itself, into the topic; returns all. */
  private Map<String, String> olderMessages() throws Exception {
    String subject = "ntfy-older-" + NtfyKit.hex(4);
    String owner = token(idpA, subject, subject + "@example.org");
    int tenant = signUp(owner, "Ntfy older");
    String text = "older feedback " + NtfyKit.hex(8);
    Reply sent = post("/api/feedback", owner, tenant, "{\"message\":\"" + text + "\"}");
    assertEquals(204, sent.status(), "an older message is sent: " + sent.body());
    Map<String, String> older = messages();
    assertTrue(older.values().stream().anyMatch(m -> m.contains(text)), "older message in topic");
    assertEquals(200, readerRead(), "the reader has access");
    return older;
  }

  /** Asserts that the script ended within its limit and failed. */
  private static void assertFailed(String fault, NtfyKit.Run run) {
    assertNotEquals(-1, run.exit(), fault + ": feedback.sh ended within its limit: " + run.all());
    assertNotEquals(0, run.exit(), fault + ": feedback.sh must fail: " + run.all());
  }

  @Test
  void theCiScriptPassesWhenExactlyItsOwnMessageArrives() throws Exception {
    ready();
    Map<String, String> before = messages();
    NtfyKit.Run right = script("right", RecordingProxy.Mode.FORWARD);
    assertEquals(0, right.exit(), "feedback.sh on the correct setup: " + right.all());
    String marker = marker();
    assertTrue(before.values().stream().noneMatch(m -> m.contains(marker)), "new: " + marker);
    Map<String, String> added = added(before, messages());
    assertEquals(1, added.size(), "exactly one new message in the topic: " + added);
    String message = added.values().iterator().next();
    assertTrue(message.contains(marker), "the new message carries " + marker + ": " + message);
  }

  @Test
  void theCiScriptFailsWhenTheApplicationAnswers204WithoutDelivering() throws Exception {
    ready();
    Map<String, String> older = olderMessages();
    NtfyKit.Run run = script("swallowed", RecordingProxy.Mode.ANSWER_204_WITHOUT_FORWARDING);
    assertFailed("204 without delivery", run);
    marker();
    assertEquals(Set.copyOf(older.keySet()), messages().keySet(), "nothing new arrived");
  }

  @Test
  void theCiScriptFailsWhenTheApplicationDeliversButAnswers503() throws Exception {
    ready();
    Map<String, String> older = olderMessages();
    NtfyKit.Run run = script("refused", RecordingProxy.Mode.FORWARD_THEN_503);
    assertFailed("503 after delivery", run);
    String marker = marker();
    Map<String, String> added = added(older, messages());
    assertEquals(1, added.size(), "the message arrived despite the 503: " + added);
    assertTrue(added.values().iterator().next().contains(marker), "it carries " + marker);
  }

  @Test
  void theCiScriptFailsWhenTheNtfyAccessIsWrong() throws Exception {
    ready();
    String writerUser = env.getOrDefault("NTFY_WRITER_USER", "");
    assertFalse(writerUser.isEmpty(), "NTFY_WRITER_USER in .env");
    assertEquals(200, readerRead(), "the reader has access before the faults");

    String password = env.get(READER_KEY);
    assertFailsOn(
        "wrong reader password",
        () -> kit.set(READER_KEY, NtfyKit.hex(16)),
        () -> kit.set(READER_KEY, password),
        () -> assertTrue(readerRead() >= 400, "the reader is refused with the wrong password"));
    assertEquals(200, readerRead(), "the reader password is restored");

    assertFailsOn(
        "anonymous read allowed",
        () -> access("everyone", topic(), "read-only"),
        () -> access("--reset", "everyone", topic()),
        () -> assertEquals(200, anonymousRead(), "anonymous reading is allowed"));
    assertEquals(403, anonymousRead(), "anonymous reading is denied again");

    assertFailsOn(
        "write token allowed to read",
        () -> access(writerUser, topic(), "read-write"),
        () -> access(writerUser, topic(), "write-only"),
        () -> assertEquals(200, writerRead(), "the write token may read"));
    assertEquals(403, writerRead(), "the write token is write-only again");
  }
}
