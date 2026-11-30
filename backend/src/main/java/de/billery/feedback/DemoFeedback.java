package de.billery.feedback;

import de.billery.config.AppVersion;
import de.billery.config.DemoMode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Feedback from visitors of the public demo to its operator (#60), delivered at once to an <a
 * href="https://ntfy.sh">ntfy</a> topic as a push notification.
 *
 * <p>The demo has no mail account on purpose and is reset every night by dropping its volumes, so
 * nothing is stored here: the message leaves the server right away or is refused. Active only when
 * <b>both</b> hold: the instance is the demo ({@code BILLERY_DEMO=true}) and the operator set a
 * topic URL ({@link #enabled()}) ({@code BILLERY_DEMO_FEEDBACK_NTFY}, optionally with an access
 * token {@code BILLERY_DEMO_FEEDBACK_NTFY_TOKEN}). Any other installation (self-host, desktop) has
 * no feedback at all, whatever is configured; SaaS does not contain this bean.
 *
 * <p>The topic URL comes only from the configuration and never reaches the browser. The form is
 * open to anyone, so the server limits it: {@link #PER_ADDRESS_PER_HOUR} and {@link
 * #PER_ADDRESS_PER_DAY} per source address, {@link #ALL_PER_HOUR} in total (so nobody floods the
 * operator's phone), every attempt counted (an invalid one too), {@link #MAX_BODY_BYTES} of request
 * body and {@link #MAX_LENGTH} characters, and a hidden field that people leave empty and bots fill
 * (such a message is dropped silently). Counted in memory: the demo is one instance and is reset
 * nightly anyway.
 */
@Service
@Profile("!saas")
public class DemoFeedback {

  /** The longest message. */
  public static final int MAX_LENGTH = 2000;

  /**
   * The largest request body the endpoint reads (JSON of the longest message, an address, a page
   * and some escaping); anything larger is refused before it is parsed.
   */
  public static final int MAX_BODY_BYTES = 16 * 1024;

  /** Messages per source address and hour. */
  static final int PER_ADDRESS_PER_HOUR = 5;

  /** Messages per source address and day. */
  static final int PER_ADDRESS_PER_DAY = 20;

  /** Messages from everybody per hour. */
  static final int ALL_PER_HOUR = 30;

  private static final Duration HOUR = Duration.ofHours(1);
  private static final Duration DAY = Duration.ofDays(1);
  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final int MAX_ADDRESSES = 10_000;
  private static final Pattern EMAIL = Pattern.compile("[^\\s@]{1,64}@[^\\s@]+\\.[^\\s@]{2,}");
  private static final Logger LOGGER = Logger.getLogger(DemoFeedback.class.getName());

  private final boolean demo;
  private final String topic;
  private final String token;
  private final AppVersion version;
  private final HttpClient client;
  private final Clock clock;

  private final Map<String, Deque<Instant>> perAddress = new HashMap<>();
  private final Deque<Instant> all = new ArrayDeque<>();

  /** What the visitor chose, as shown in the notification (never free text in a header). */
  enum Category {
    IDEA("Idee"),
    PROBLEM("Problem"),
    QUESTION("Frage");

    private final String label;

    Category(String label) {
      this.label = label;
    }
  }

  /** What happened to a message. */
  public enum Outcome {
    /** Delivered (or dropped silently because a bot filled the hidden field). */
    SENT,
    /** Empty or too long. */
    INVALID,
    /** Over one of the limits. */
    LIMITED,
    /** The topic did not accept it. */
    FAILED
  }

  /**
   * A message from the form.
   *
   * @param message the text
   * @param category {@code idea}, {@code problem}, {@code question} or nothing
   * @param email an address for a reply, or nothing
   * @param page the path of the page it was sent from
   * @param language the interface language
   * @param website the hidden field; anything in it marks a bot
   */
  public record Message(
      String message,
      String category,
      String email,
      String page,
      String language,
      String website) {}

  /**
   * @param demo the public demo
   * @param topic {@code BILLERY_DEMO_FEEDBACK_NTFY}, e.g. {@code https://ntfy.sh/<secret topic>}
   * @param token {@code BILLERY_DEMO_FEEDBACK_NTFY_TOKEN}, for a topic with access control
   * @param version this build's version, sent along
   */
  @Autowired
  public DemoFeedback(
      DemoMode demo,
      @Value("${billery.demo-feedback.ntfy:${BILLERY_DEMO_FEEDBACK_NTFY:}}") String topic,
      @Value("${billery.demo-feedback.ntfy-token:${BILLERY_DEMO_FEEDBACK_NTFY_TOKEN:}}")
          String token,
      AppVersion version) {
    this(
        demo.isActive(),
        topic,
        token,
        version,
        HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build(),
        Clock.systemUTC());
  }

  DemoFeedback(
      boolean demo,
      String topic,
      String token,
      AppVersion version,
      HttpClient client,
      Clock clock) {
    this.demo = demo;
    this.topic = topic == null ? "" : topic.trim();
    this.token = token == null ? "" : token.trim();
    this.version = version;
    this.client = client;
    this.clock = clock;
  }

  /**
   * @return whether the form is offered: the demo with a topic over {@code https}, or over {@code
   *     http} on this host (a self-hosted ntfy next to the demo); never plain text over the network
   */
  public boolean enabled() {
    return demo
        && (topic.startsWith("https://")
            || topic.startsWith("http://127.0.0.1:")
            || topic.startsWith("http://localhost:"));
  }

  /**
   * Counts and delivers a message (for callers that have the message already).
   *
   * @param message the form
   * @param address the source address of the request (for the limits)
   * @return what happened
   */
  public Outcome send(Message message, String address) {
    if (!enabled()) {
      return Outcome.FAILED;
    }
    if (!admit(address)) {
      return Outcome.LIMITED;
    }
    return deliver(message);
  }

  /**
   * Counts one attempt against the limits. Every attempt counts, a rejected one too (too large,
   * unreadable, empty), so nobody can send without limit; the endpoint calls it before it reads the
   * body, once per request.
   *
   * @param address the source address of the request
   * @return false when a limit is reached (nothing counted then)
   */
  public boolean admit(String address) {
    return enabled() && take(address == null ? "?" : address);
  }

  /**
   * Checks and delivers a message that was admitted ({@link #admit(String)}).
   *
   * @param message the form
   * @return what happened
   */
  public Outcome deliver(Message message) {
    if (!enabled()) {
      return Outcome.FAILED;
    }
    String text = message.message() == null ? "" : message.message().strip();
    if (text.isEmpty() || text.length() > MAX_LENGTH) {
      return Outcome.INVALID;
    }
    if (message.website() != null && !message.website().isBlank()) {
      return Outcome.SENT; // a bot: looks delivered, goes nowhere
    }
    try {
      HttpRequest.Builder request =
          HttpRequest.newBuilder(URI.create(topic))
              .timeout(TIMEOUT)
              .header("Title", "Billery demo feedback")
              .header("Tags", "speech_balloon")
              .header("Content-Type", "text/plain; charset=utf-8")
              .POST(
                  HttpRequest.BodyPublishers.ofString(body(message, text), StandardCharsets.UTF_8));
      if (!token.isEmpty()) {
        request.header("Authorization", "Bearer " + token);
      }
      HttpResponse<Void> response =
          client.send(request.build(), HttpResponse.BodyHandlers.discarding());
      if (response.statusCode() / 100 != 2) {
        LOGGER.log(
            Level.WARNING, "Demo feedback refused by the topic: HTTP {0}", response.statusCode());
        return Outcome.FAILED;
      }
      return Outcome.SENT;
    } catch (IOException e) {
      LOGGER.log(Level.WARNING, "Demo feedback not delivered: {0}", e.getMessage());
      return Outcome.FAILED;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Outcome.FAILED;
    }
  }

  /** The notification text: the message, then what the form says is sent along. */
  private String body(Message message, String text) {
    StringBuilder body = new StringBuilder();
    category(message.category()).ifPresent(c -> body.append('[').append(c.label).append("] "));
    body.append(text).append("\n\n");
    String email = message.email() == null ? "" : message.email().strip();
    if (EMAIL.matcher(email).matches() && email.length() <= 200) {
      body.append("Antwort an: ").append(email).append('\n');
    }
    String page = message.page() == null ? "" : message.page().strip();
    if (page.startsWith("/") && page.length() <= 200) {
      body.append("Seite: ").append(page).append('\n');
    }
    String language = "en".equals(message.language()) ? "en" : "de";
    body.append("Sprache: ").append(language).append(" · Version: ").append(version.version());
    return body.toString();
  }

  private static java.util.Optional<Category> category(String value) {
    if (value == null) {
      return java.util.Optional.empty();
    }
    for (Category category : Category.values()) {
      if (category.name().equalsIgnoreCase(value.strip())) {
        return java.util.Optional.of(category);
      }
    }
    return java.util.Optional.empty();
  }

  /** Counts one message against the limits; false (nothing counted) when one is reached. */
  private synchronized boolean take(String address) {
    Instant now = clock.instant();
    prune(all, now.minus(HOUR));
    if (all.size() >= ALL_PER_HOUR) {
      return false;
    }
    if (perAddress.size() > MAX_ADDRESSES) {
      perAddress.values().removeIf(times -> prune(times, now.minus(DAY)).isEmpty());
    }
    String key = address.toLowerCase(Locale.ROOT);
    Deque<Instant> times =
        prune(perAddress.computeIfAbsent(key, k -> new ArrayDeque<>()), now.minus(DAY));
    long lastHour = times.stream().filter(t -> t.isAfter(now.minus(HOUR))).count();
    if (times.size() >= PER_ADDRESS_PER_DAY || lastHour >= PER_ADDRESS_PER_HOUR) {
      return false;
    }
    times.addLast(now);
    all.addLast(now);
    return true;
  }

  private static Deque<Instant> prune(Deque<Instant> times, Instant before) {
    while (!times.isEmpty() && !times.peekFirst().isAfter(before)) {
      times.removeFirst();
    }
    return times;
  }
}
