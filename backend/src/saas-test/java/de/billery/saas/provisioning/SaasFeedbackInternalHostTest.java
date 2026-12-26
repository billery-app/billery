package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** #174: plain HTTP to one explicitly named Compose service, and to nothing else. */
class SaasFeedbackInternalHostTest {
  private static final String VARIABLE = "BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST";
  private static final List<String> ENV =
      List.of("BILLERY_SAAS_FEEDBACK_NTFY", "BILLERY_SAAS_FEEDBACK_NTFY_TOKEN", VARIABLE);
  private static final String P = "billery.saas-feedback.ntfy";
  private static final List<String> PROPERTY = List.of(P, P + "-token", P + "-internal-host");
  private static final String TOKEN = "tk_publish";
  private static final String LABEL_63 = "x" + "a".repeat(61) + "z";
  private static final String MARK = "q7z";

  /** A context without host env or JVM properties; values: URL, token, host (null: no key). */
  private static SaasFeedbackSender sender(boolean env, String... values) {
    List<String> keys = env ? ENV : PROPERTY;
    Map<String, Object> source = new HashMap<>();
    for (int i = 0; i < keys.size(); i++) {
      if (values[i] != null) {
        source.put(keys.get(i), values[i]);
      }
    }
    try (var context = new AnnotationConfigApplicationContext()) {
      var environment = context.getEnvironment();
      environment.setActiveProfiles("saas");
      MutablePropertySources sources = environment.getPropertySources();
      sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
      sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
      sources.addFirst(
          env
              ? new SystemEnvironmentPropertySource("compose", source)
              : new MapPropertySource("properties", source));
      context.register(SaasFeedbackSender.class);
      context.refresh();
      return context.getBean(SaasFeedbackSender.class);
    }
  }

  private static List<String> split(String values) {
    return List.of(values.split(" "));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aMissingOrBlankOptInKeepsInternalHostsClosed(boolean env) {
    for (String host : Arrays.asList(null, "", "   ")) {
      for (String url : split("http://ntfy/feedback http://ntfy:80/feedback")) {
        assertFalse(sender(env, url, TOKEN, host).enabled(), host + " " + url);
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aValidSingleLabelOpensExactlyThatHost(boolean env) {
    for (String label : List.of("ntfy", "feedback-1", "a", "1ntfy", "1-2", LABEL_63)) {
      String upper = label.toUpperCase(Locale.ROOT);
      for (String host : List.of(label, "  " + upper + " ")) {
        for (String url :
            List.of(
                "http://" + label + "/feedback",
                "http://" + label + ":8080/feedback",
                "http://" + upper + ":80/feed_back-1")) {
          assertTrue(sender(env, url, TOKEN, host).enabled(), host + " " + url);
        }
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void anInvalidOrMismatchedOptInStaysClosed(boolean env) {
    List<String> invalid = new ArrayList<>(List.of(LABEL_63 + "b"));
    invalid.addAll(split("ntfy.internal ntfy.example.org ntfy. 10.0.0.5 172.18.0.3 [fd00::5]"));
    invalid.addAll(split("fd00::5 2130706433 ntfy_1 -ntfy ntfy- ntfy* ntfy/ *"));
    for (String host : invalid) {
      for (String url :
          List.of("http://" + host + "/feedback", "http://ntfy/feedback", "http://[fd00::5]/t")) {
        assertFalse(sender(env, url, TOKEN, host).enabled(), host + " " + url);
      }
    }
    for (String url : split("http://other/feedback http://ntfy.internal/feedback http://ntfy1/t")) {
      assertFalse(sender(env, url, TOKEN, "ntfy").enabled(), url);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void anOptInStillRequiresATokenAndOneTopic(boolean env) {
    for (String token : Arrays.asList(null, "", "  ", "bad\ntoken", "tök")) {
      assertFalse(sender(env, "http://ntfy/feedback", token, "ntfy").enabled(), token);
    }
    List<String> urls = new ArrayList<>(Arrays.asList(null, ""));
    urls.addAll(split("http://ntfy http://ntfy/ http://ntfy/a/b http://ntfy/a.b"));
    urls.addAll(split("http://ntfy/feedback?x=1 http://ntfy/feedback#f ftp://ntfy/feedback"));
    // nosemgrep: javascript.lang.security.detect-insecure-websocket.detect-insecure-websocket
    urls.addAll(split("http://user@ntfy/feedback ws://ntfy/feedback http://ntfy:0/feedback"));
    urls.add("http://ntfy:70000/feedback");
    for (String url : urls) {
      assertFalse(sender(env, url, TOKEN, "ntfy").enabled(), url);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void httpsAndLoopbackAreUnchanged(boolean env) {
    for (String host : Arrays.asList(null, "", "ntfy")) {
      for (String url :
          split("https://example.org/topic http://localhost:8080/t http://127.0.0.1/t")) {
        assertTrue(sender(env, url, TOKEN, host).enabled(), host + " " + url);
      }
      assertTrue(sender(env, "http://[::1]:2586/t", TOKEN, host).enabled(), host);
      assertFalse(sender(env, "http://example.org/topic", TOKEN, host).enabled(), host);
    }
  }

  @Test
  void aClosedLoopbackPortIsStillUnavailable() throws IOException {
    int port;
    // nosemgrep: java.lang.security.audit.crypto.unencrypted-socket.unencrypted-socket
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      port = socket.getLocalPort();
    }
    SaasFeedbackSender sender = sender(true, "http://localhost:" + port + "/test", TOKEN, "ntfy");
    assertEquals(SaasFeedback.Outcome.UNAVAILABLE, sender.publish("test"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void startupNeverLogsTheConfiguredValues(boolean env) {
    String url = "http://sentinel-host-" + MARK + "/sentinel-topic-" + MARK;
    List<String> urls = List.of(url, url + "?" + MARK, "http://x y/" + MARK, url + "#" + MARK);
    List<String> hosts = List.of("sentinel_host_" + MARK, "other-" + MARK, "s." + MARK);
    String token = "sentinel-token-" + MARK;
    List<String> logged =
        logged(
            () ->
                hosts.forEach(
                    h -> urls.forEach(u -> assertFalse(sender(env, u, token, h).enabled()))));
    logged.forEach(text -> assertFalse(text.contains(MARK), text));
  }

  @Test
  void aConnectionFailureToTheInternalHostRevealsNothing() throws ReflectiveOperationException {
    Constructor<?> internal =
        Arrays.stream(SaasFeedbackSender.class.getDeclaredConstructors())
            .filter(c -> c.getParameterCount() == 4)
            .filter(c -> c.getParameterTypes()[3] == HttpClient.class)
            .findFirst()
            .orElse(null);
    assertNotNull(internal, "SaasFeedbackSender(String, String, String, HttpClient) is missing");
    FailingHttpClient client = new FailingHttpClient(MARK);
    SaasFeedbackSender sender =
        (SaasFeedbackSender)
            internal.newInstance(
                "http://ntfy-" + MARK + "/topic-" + MARK, "token-" + MARK, "ntfy-" + MARK, client);
    assertTrue(sender.enabled());
    AtomicReference<SaasFeedback.Outcome> outcome = new AtomicReference<>();
    List<String> logged = logged(() -> outcome.set(sender.publish("test")));
    assertEquals(SaasFeedback.Outcome.UNAVAILABLE, outcome.get());
    assertEquals(1, client.calls, "the stub must receive the request");
    assertTrue(logged.stream().noneMatch(text -> text.contains(MARK)), logged::toString);
  }

  @Test
  void composePassesTheOptInOnlyToTheBackend() throws IOException {
    Map<String, Object> compose =
        new Yaml(new SafeConstructor(new LoaderOptions()))
            .load(Files.readString(Path.of("../deploy/saas/docker-compose.yml")));
    Map<?, ?> services = assertInstanceOf(Map.class, compose.get("services"));
    assertNotNull(services.get("backend"), "services.backend");
    for (var service : services.entrySet()) {
      Object environment = ((Map<?, ?>) service.getValue()).get("environment");
      if ("backend".equals(service.getKey())) {
        Map<?, ?> values = assertInstanceOf(Map.class, environment);
        assertEquals("${" + VARIABLE + ":-}", values.get(VARIABLE));
      } else if (environment != null) {
        assertFalse(environment.toString().contains(VARIABLE), service.getKey().toString());
      }
    }
  }

  @Test
  void theOptInIsDocumentedConsistently() throws IOException {
    List<String> saas = Files.readAllLines(Path.of("../deploy/saas/.env.example"));
    int entry = saas.indexOf(VARIABLE + "=");
    int token = saas.indexOf("BILLERY_SAAS_FEEDBACK_NTFY_TOKEN=");
    assertTrue(entry >= 0 && token >= 0 && Math.abs(entry - token) <= 3, "deploy/saas/.env");
    List<String> root = Files.readAllLines(Path.of("../.env.example"));
    assertTrue(root.stream().anyMatch(l -> l.startsWith("#") && l.contains(VARIABLE)));
    assertTrue(root.stream().noneMatch(l -> !l.strip().startsWith("#") && l.contains(VARIABLE)));
    String row =
        Files.readAllLines(Path.of("../docs/reference/env-vars.md")).stream()
            .filter(l -> l.startsWith("| `" + VARIABLE + "`"))
            .findFirst()
            .orElse("");
    assertTrue(
        row.contains("not digits only") && !row.contains("at least one letter"), "env-vars.md");
  }

  /** Runs the action and returns every message and throwable text of the sender's logger. */
  private static List<String> logged(Runnable action) {
    Logger logger = (Logger) LoggerFactory.getLogger(SaasFeedbackSender.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    Level level = logger.getLevel();
    appender.start();
    logger.addAppender(appender);
    logger.setLevel(Level.TRACE);
    try {
      action.run();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(level);
    }
    List<String> texts = new ArrayList<>();
    for (ILoggingEvent event : appender.list) {
      texts.add(event.getFormattedMessage());
      for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
        texts.add(t.getClassName() + ": " + t.getMessage());
      }
    }
    return texts;
  }
}
