package de.billery.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import de.billery.TestWiring;
import de.billery.api.controller.UpdateController;
import de.billery.config.AppVersion;
import de.billery.config.DemoMode;
import de.billery.data.TestDatabaseConfig;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * {@link UpdateCheck} and {@link UpdateController} (#54), against a local server in GitHub's place:
 * the comparison, the switches of operator and app, the cache and a failing answer.
 */
class UpdateCheckTest {

  private HttpServer github;
  private final AtomicInteger requests = new AtomicInteger();
  private final AtomicReference<String> answer = new AtomicReference<>();
  private final AtomicInteger status = new AtomicInteger(200);
  private final AtomicReference<Instant> now =
      new AtomicReference<>(Instant.parse("2026-12-01T10:00:00Z"));

  @BeforeAll
  static void database() throws Exception {
    TestDatabaseConfig.setupH2Database();
  }

  @AfterAll
  static void resetDatabase() {
    TestDatabaseConfig.resetDatabaseConfig();
  }

  @BeforeEach
  void start() throws Exception {
    TestDatabaseConfig.clearData();
    answer.set(release("v0.4.0"));
    github = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    github.createContext(
        "/latest",
        exchange -> {
          requests.incrementAndGet();
          byte[] bytes = answer.get().getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(status.get(), bytes.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    github.start();
  }

  @AfterEach
  void stop() {
    github.stop(0);
  }

  private static String release(String tag) {
    return "{\"tag_name\":\""
        + tag
        + "\",\"html_url\":\"https://github.com/billery-app/billery/releases/tag/"
        + tag
        + "\",\"body\":\"…\"}";
  }

  private UpdateCheck check(String version, boolean demo, boolean operator) {
    Clock clock =
        new Clock() {
          @Override
          public ZoneOffset getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(java.time.ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return now.get();
          }
        };
    return new UpdateCheck(
        new AppVersion(version),
        new DemoMode(demo),
        TestWiring.settingsRepository(),
        operator,
        URI.create("http://127.0.0.1:" + github.getAddress().getPort() + "/latest"),
        HttpClient.newHttpClient(),
        clock);
  }

  @Test
  void reportsANewerReleaseWithItsPage() throws IOException {
    Map<String, Object> state = check("0.3.0", false, true).state(false);
    assertEquals("0.3.0", state.get("current"));
    assertEquals(true, state.get("enabled"));
    assertEquals("0.4.0", state.get("latest"));
    assertEquals(true, state.get("available"));
    assertEquals(false, state.get("failed"));
    assertEquals(
        "https://github.com/billery-app/billery/releases/tag/v0.4.0", state.get("releaseUrl"));
    assertEquals("2026-12-01T10:00:00Z", state.get("checkedAt"));
  }

  @Test
  void theSameOrAnOlderReleaseIsNoUpdate() {
    answer.set(release("v0.3.0"));
    assertEquals(false, check("0.3.0", false, true).state(false).get("available"));
    answer.set(release("v0.2.0"));
    assertEquals(false, check("0.3.0", false, true).state(true).get("available"));
  }

  @Test
  void asksGitHubAgainOnlyWhenTheAnswerIsOldOrTheUserAsks() {
    UpdateCheck updates = check("0.3.0", false, true);
    updates.state(false);
    updates.state(false);
    assertEquals(1, requests.get(), "the answer is kept");
    updates.state(true);
    assertEquals(1, requests.get(), "'Jetzt prüfen' right after a check asks nobody");
    now.set(now.get().plus(Duration.ofMinutes(2)));
    updates.state(true);
    assertEquals(2, requests.get(), "'Jetzt prüfen' asks again");
    now.set(now.get().plus(UpdateCheck.FRESH).plusSeconds(1));
    updates.state(false);
    assertEquals(3, requests.get(), "an old answer is renewed");
  }

  @Test
  void aFailedAnswerIsReportedAndRetriedLater() {
    status.set(503);
    UpdateCheck updates = check("0.3.0", false, true);
    Map<String, Object> state = updates.state(false);
    assertEquals(true, state.get("failed"));
    assertNull(state.get("available"));
    updates.state(false);
    assertEquals(1, requests.get(), "no request per page view after a failure");
    status.set(200);
    now.set(now.get().plus(UpdateCheck.RETRY_AFTER).plusSeconds(1));
    assertEquals(true, updates.state(false).get("available"));
  }

  @Test
  void nobodyMakesItAskGitHubMoreThanOnceAMinute() {
    status.set(503);
    UpdateCheck updates = check("0.3.0", false, true);
    UpdateController controller = new UpdateController(updates);
    for (int i = 0; i < 20; i++) {
      controller.updateState(true);
      controller.switchUpdateCheck(Map.of("enabled", false));
      controller.switchUpdateCheck(Map.of("enabled", true));
    }
    assertEquals(1, requests.get(), "a failure, 'Jetzt prüfen' and the switch ask once");
    assertEquals(true, controller.updateState(true).get("failed"));
    now.set(now.get().plus(UpdateCheck.MIN_INTERVAL));
    controller.updateState(true);
    assertEquals(2, requests.get(), "after a minute 'Jetzt prüfen' asks again");
  }

  @Test
  void anAnswerThatIsNoReleaseIsAFailure() {
    answer.set("{\"tag_name\":\"nightly\",\"html_url\":\"https://github.com/x\"}");
    assertEquals(true, check("0.3.0", false, true).state(false).get("failed"));
    answer.set("{\"tag_name\":\"v9.9.9\",\"html_url\":\"https://evil.example/download\"}");
    assertEquals(
        true,
        check("0.3.0", false, true).state(true).get("failed"),
        "a page outside GitHub is never linked");
  }

  @Test
  void switchedOffInTheAppItAsksNobody() {
    UpdateCheck updates = check("0.3.0", false, true);
    updates.setEnabled(false);
    Map<String, Object> state = updates.state(true);
    assertEquals(false, state.get("enabled"));
    assertEquals(true, state.get("configurable"));
    assertFalse(state.containsKey("latest"));
    assertEquals(0, requests.get());
    updates.setEnabled(true);
    assertEquals(true, updates.state(false).get("available"));
  }

  @Test
  void theOperatorTheDemoAndADevBuildSwitchItOffForGood() {
    for (UpdateCheck updates :
        new UpdateCheck[] {
          check("0.3.0", false, false), check("0.3.0", true, true), check("dev", false, true)
        }) {
      Map<String, Object> state = updates.state(true);
      assertEquals(false, state.get("enabled"));
      assertEquals(false, state.get("configurable"));
      UpdateController controller = new UpdateController(updates);
      assertEquals(
          HttpStatus.CONFLICT,
          controller.switchUpdateCheck(Map.of("enabled", true)).getStatusCode());
      assertEquals(false, controller.updateState(true).get("enabled"));
    }
    assertEquals(0, requests.get());
  }

  @Test
  void theControllerSwitchesTheCheck() {
    UpdateController controller = new UpdateController(check("0.3.0", false, true));
    assertEquals(HttpStatus.BAD_REQUEST, controller.switchUpdateCheck(Map.of()).getStatusCode());
    var off = controller.switchUpdateCheck(Map.of("enabled", false));
    assertEquals(HttpStatus.OK, off.getStatusCode());
    assertEquals(false, off.getBody().get("enabled"));
    assertTrue(
        (Boolean) controller.switchUpdateCheck(Map.of("enabled", true)).getBody().get("enabled"));
  }
}
