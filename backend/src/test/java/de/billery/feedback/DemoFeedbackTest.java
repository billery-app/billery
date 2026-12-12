package de.billery.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import de.billery.TestStatus;
import de.billery.api.controller.DemoFeedbackController;
import de.billery.config.AppVersion;
import de.billery.feedback.DemoFeedback.Message;
import de.billery.feedback.DemoFeedback.Outcome;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * {@link DemoFeedback} and {@link DemoFeedbackController} (#60), against a local server in ntfy's
 * place: only the demo with a topic offers it, what is sent, the limits and the hidden field.
 */
class DemoFeedbackTest {

  private HttpServer ntfy;
  private final List<String> bodies = new CopyOnWriteArrayList<>();
  private final List<Map<String, String>> headers = new CopyOnWriteArrayList<>();
  private final AtomicInteger status = new AtomicInteger(200);
  private final AtomicReference<Instant> now =
      new AtomicReference<>(Instant.parse("2026-12-01T10:00:00Z"));

  @BeforeEach
  void start() throws Exception {
    ntfy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ntfy.createContext(
        "/secret-topic",
        exchange -> {
          bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          headers.add(
              Map.of(
                  "Title", String.valueOf(exchange.getRequestHeaders().getFirst("Title")),
                  "Authorization",
                      String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))));
          exchange.sendResponseHeaders(status.get(), -1);
          try (OutputStream out = exchange.getResponseBody()) {
            out.flush();
          }
        });
    ntfy.start();
  }

  @AfterEach
  void stop() {
    ntfy.stop(0);
  }

  private String topic() {
    return "http://127.0.0.1:" + ntfy.getAddress().getPort() + "/secret-topic";
  }

  private DemoFeedback feedback(boolean demo, String topic, String token) {
    Clock clock =
        new Clock() {
          @Override
          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return now.get();
          }
        };
    return new DemoFeedback(
        demo, topic, token, new AppVersion("0.4.0"), HttpClient.newHttpClient(), clock);
  }

  /** A POST of the SPA's JSON with the given message text. */
  private static MockHttpServletRequest post(String text) {
    return post(
        ("{\"message\":\""
                + text
                + "\",\"category\":null,\"email\":\"\",\"page\":\"/\","
                + "\"language\":\"de\",\"website\":\"\"}")
            .getBytes(StandardCharsets.UTF_8));
  }

  private static MockHttpServletRequest post(byte[] body) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/demo/feedback");
    request.setContentType("application/json");
    request.setContent(body);
    return request;
  }

  private static Message message(String text) {
    return new Message(text, null, null, null, "de", null);
  }

  @Test
  void onlyTheDemoWithATopicOffersIt() throws Exception {
    assertTrue(feedback(true, topic(), "").enabled());
    assertFalse(feedback(false, topic(), "").enabled(), "a normal installation never");
    assertFalse(feedback(true, "", "").enabled(), "the demo without a topic");
    assertFalse(
        feedback(true, "http://ntfy.example.com/topic", "").enabled(),
        "no plain text over the network");
    assertTrue(feedback(true, "https://ntfy.sh/topic", "").enabled());

    DemoFeedbackController controller = new DemoFeedbackController(feedback(false, topic(), ""));
    assertEquals(false, controller.feedbackState().get("enabled"));
    assertEquals(HttpStatus.NOT_FOUND, TestStatus.of(() -> controller.sendFeedback(post("Hallo"))));
    assertTrue(bodies.isEmpty());
  }

  @Test
  void deliversTheMessageWithWhatTheFormSaysIsSent() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "tk_secret");
    Outcome outcome =
        demo.send(
            new Message(
                "  Ein Export als CSV wäre schön.  ",
                "idea",
                "anna@example.com",
                "/invoices",
                "en",
                ""),
            "203.0.113.7");
    assertEquals(Outcome.SENT, outcome);
    assertEquals(1, bodies.size());
    assertEquals(
        "[Idee] Ein Export als CSV wäre schön.\n\n"
            + "Antwort an: anna@example.com\n"
            + "Seite: /invoices\n"
            + "Sprache: en · Version: 0.4.0",
        bodies.get(0));
    assertEquals("Billery demo feedback", headers.get(0).get("Title"));
    assertEquals("Bearer tk_secret", headers.get(0).get("Authorization"));
  }

  @Test
  void leavesOutWhatIsNotValid() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    demo.send(
        new Message("Frage", "<script>", "keine-adresse", "https://evil.example", "xx", null),
        "203.0.113.7");
    assertEquals("Frage\n\nSprache: de · Version: 0.4.0", bodies.get(0));
    assertEquals("null", headers.get(0).get("Authorization"), "no token, no header");
  }

  @Test
  void refusesAnEmptyOrTooLongMessage() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    assertEquals(Outcome.INVALID, demo.send(message("   "), "a"));
    assertEquals(Outcome.INVALID, demo.send(message("x".repeat(DemoFeedback.MAX_LENGTH + 1)), "a"));
    assertEquals(Outcome.SENT, demo.send(message("x".repeat(DemoFeedback.MAX_LENGTH)), "a"));
    var answer = new DemoFeedbackController(demo).sendFeedback(post(""));
    assertEquals(HttpStatus.BAD_REQUEST, TestStatus.of(() -> answer));
    assertEquals("feedback.invalid", answer.getBody().get("code"));
  }

  @Test
  void limitsEachAddressAndEverybody() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    for (int i = 0; i < DemoFeedback.PER_ADDRESS_PER_HOUR; i++) {
      assertEquals(Outcome.SENT, demo.send(message("n" + i), "198.51.100.1"));
    }
    assertEquals(Outcome.LIMITED, demo.send(message("one more"), "198.51.100.1"));
    assertEquals(Outcome.SENT, demo.send(message("another visitor"), "198.51.100.2"));

    now.set(now.get().plus(Duration.ofMinutes(61)));
    assertEquals(Outcome.SENT, demo.send(message("next hour"), "198.51.100.1"));

    int inThisHour = 1; // "next hour" above
    Outcome last = Outcome.SENT;
    for (int i = 0; i < 100 && last == Outcome.SENT; i++) {
      last = demo.send(message("crowd"), "192.0.2." + i);
      if (last == Outcome.SENT) {
        inThisHour++;
      }
    }
    assertEquals(Outcome.LIMITED, last, "everybody together is limited too");
    assertEquals(DemoFeedback.ALL_PER_HOUR, inThisHour);
    int delivered = bodies.size();

    var answer = new DemoFeedbackController(demo).sendFeedback(post("x"));
    assertEquals(HttpStatus.TOO_MANY_REQUESTS, answer.getStatusCode());
    assertEquals("feedback.limit", answer.getBody().get("code"));
    assertEquals(delivered, bodies.size());
  }

  @Test
  void aDayLimitHoldsAcrossHours() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    int sent = 0;
    for (int hour = 0; hour < 24; hour++) {
      for (int i = 0; i < DemoFeedback.PER_ADDRESS_PER_HOUR; i++) {
        if (demo.send(message("m"), "198.51.100.9") == Outcome.SENT) {
          sent++;
        }
      }
      now.set(now.get().plus(Duration.ofMinutes(61)));
    }
    assertEquals(DemoFeedback.PER_ADDRESS_PER_DAY, sent);
  }

  @Test
  void aBodyAboveTheLimitIsRefusedBeforeItIsParsed() throws Exception {
    DemoFeedbackController controller = new DemoFeedbackController(feedback(true, topic(), ""));
    byte[] huge = new byte[DemoFeedback.MAX_BODY_BYTES + 1];
    java.util.Arrays.fill(huge, (byte) 'x');
    var answer = controller.sendFeedback(post(huge));
    assertEquals(HttpStatus.CONTENT_TOO_LARGE, answer.getStatusCode());
    assertEquals("feedback.invalid", answer.getBody().get("code"));

    // without a Content-Length (chunked): read up to the limit only
    MockHttpServletRequest chunked = post(huge);
    chunked.removeHeader("Content-Length");
    chunked.setContent(huge);
    assertEquals(HttpStatus.CONTENT_TOO_LARGE, controller.sendFeedback(chunked).getStatusCode());

    assertEquals(
        HttpStatus.BAD_REQUEST,
        TestStatus.of(
            () -> controller.sendFeedback(post("{not json".getBytes(StandardCharsets.UTF_8)))));
    assertEquals(HttpStatus.NO_CONTENT, controller.sendFeedback(post("Hallo")).getStatusCode());
    assertEquals(1, bodies.size(), "only the valid one was delivered");
  }

  @Test
  void tooLargeAndUnreadableBodiesCountAgainstTheLimitToo() throws Exception {
    DemoFeedbackController controller = new DemoFeedbackController(feedback(true, topic(), ""));
    byte[] huge = new byte[DemoFeedback.MAX_BODY_BYTES + 1];
    for (int i = 0; i < DemoFeedback.PER_ADDRESS_PER_HOUR; i++) {
      MockHttpServletRequest request =
          i % 2 == 0 ? post(huge) : post("{not json".getBytes(StandardCharsets.UTF_8));
      assertTrue(controller.sendFeedback(request).getStatusCode().is4xxClientError());
    }
    var answer = controller.sendFeedback(post("Jetzt eine echte"));
    assertEquals(HttpStatus.TOO_MANY_REQUESTS, answer.getStatusCode());
    assertTrue(bodies.isEmpty());
  }

  @Test
  void invalidAttemptsCountAgainstTheLimitToo() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    for (int i = 0; i < DemoFeedback.PER_ADDRESS_PER_HOUR; i++) {
      assertEquals(Outcome.INVALID, demo.send(message(""), "198.51.100.5"));
    }
    assertEquals(Outcome.LIMITED, demo.send(message("now a real one"), "198.51.100.5"));
    assertTrue(bodies.isEmpty());
  }

  @Test
  void aBotThatFillsTheHiddenFieldSeesSuccessButNothingIsSent() throws Exception {
    DemoFeedback demo = feedback(true, topic(), "");
    assertEquals(
        Outcome.SENT,
        demo.send(new Message("Buy now", null, null, null, "de", "http://spam"), "a"));
    assertTrue(bodies.isEmpty());
  }

  @Test
  void saysSoWhenTheTopicRefuses() throws Exception {
    status.set(500);
    DemoFeedback demo = feedback(true, topic(), "");
    var answer = new DemoFeedbackController(demo).sendFeedback(post("x"));
    assertEquals(HttpStatus.BAD_GATEWAY, answer.getStatusCode());
    assertEquals("feedback.failed", answer.getBody().get("code"));
  }
}
