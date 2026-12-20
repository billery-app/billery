package de.billery.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.config.AppVersion;
import de.billery.config.DemoMode;
import de.billery.repository.UserSettingsRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Tells a self-hosted or desktop installation whether a newer Billery release exists (#54).
 *
 * <p>It asks GitHub for the newest release ({@code GET
 * https://api.github.com/repos/billery-app/billery/releases/latest}; GitHub's "latest" is never a
 * pre-release) and compares its tag with this build's version ({@link AppVersion}). That is an
 * outbound request in which GitHub sees the installation's address, so it can be switched off:
 *
 * <ul>
 *   <li>by the operator, {@code BILLERY_UPDATE_CHECK=false} (an offline installation, a company
 *       rule): then it is off and cannot be switched on in the app;
 *   <li>in the app, Einstellungen → App & Hilfe → Updates ({@code user_settings} {@code
 *       update_check}).
 * </ul>
 *
 * <p>It never asks in the public demo or for a build without a released version ({@code dev}). The
 * request carries no data of the installation (no version, no identifier) beyond what any HTTP
 * request carries. The answer is kept for {@link #FRESH} (a failure for {@link #RETRY_AFTER}), so
 * opening the app does not ask GitHub every time. Not in SaaS: there the operator updates the
 * server.
 */
@Service
@Profile("!saas")
public class UpdateCheck {

  /** The setting in {@code user_settings}: {@code false} switches the check off. */
  static final String SETTING = "update_check";

  /** The newest release of the project; "latest" skips pre-releases and drafts. */
  static final String DEFAULT_URL =
      "https://api.github.com/repos/billery-app/billery/releases/latest";

  /** How long an answer is used before GitHub is asked again. */
  static final Duration FRESH = Duration.ofHours(12);

  /** How long after a failed request the next one is made. */
  static final Duration RETRY_AFTER = Duration.ofHours(1);

  /**
   * The shortest time between two requests, whatever their result and whatever "Jetzt prüfen" or
   * the switch ask for: the endpoint has no login in self-host, so nobody may make the server
   * hammer GitHub through it.
   */
  static final Duration MIN_INTERVAL = Duration.ofMinutes(1);

  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final Logger LOGGER = Logger.getLogger(UpdateCheck.class.getName());
  private static final ObjectMapper JSON = new ObjectMapper();

  private final AppVersion version;
  private final DemoMode demo;
  private final UserSettingsRepository settings;
  private final boolean allowedByOperator;
  private final URI url;
  private final HttpClient client;
  private final Clock clock;

  /** The last answer; empty before the first check, after a failure and while switched off. */
  private Optional<Latest> latest = Optional.empty();

  private Instant nextCheck = Instant.EPOCH;

  /** When GitHub was last asked, successfully or not ({@link #MIN_INTERVAL}). */
  private Instant lastAttempt = Instant.EPOCH;

  /**
   * @param version this build's version
   * @param demo the public demo never checks
   * @param settings where the switch of Einstellungen → App & Hilfe → Updates is kept
   * @param allowedByOperator {@code BILLERY_UPDATE_CHECK}, default true
   */
  @Autowired
  public UpdateCheck(
      AppVersion version,
      DemoMode demo,
      UserSettingsRepository settings,
      @Value("${billery.update-check:${BILLERY_UPDATE_CHECK:true}}") boolean allowedByOperator) {
    this(
        version,
        demo,
        settings,
        allowedByOperator,
        URI.create(DEFAULT_URL),
        HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build(),
        Clock.systemUTC());
  }

  UpdateCheck(
      AppVersion version,
      DemoMode demo,
      UserSettingsRepository settings,
      boolean allowedByOperator,
      URI url,
      HttpClient client,
      Clock clock) {
    this.version = version;
    this.demo = demo;
    this.settings = settings;
    this.allowedByOperator = allowedByOperator;
    this.url = url;
    this.client = client;
    this.clock = clock;
  }

  /** The newest release as GitHub reported it. */
  record Latest(String version, String url, Instant checkedAt) {}

  /**
   * Whether the operator allows the check (and this is no demo and a released build).
   *
   * @return false when the switch in the app has no effect
   */
  public boolean configurable() {
    return allowedByOperator && !demo.isActive() && !"dev".equals(version.version());
  }

  /**
   * @return whether the check runs: allowed and switched on in the app
   */
  public boolean enabled() {
    return configurable() && !"false".equals(settings.getSetting(SETTING, "true"));
  }

  /**
   * Switches the check on or off (Einstellungen → App & Hilfe → Updates). Switching off forgets the
   * last answer.
   *
   * @param on the new state
   */
  public synchronized void setEnabled(boolean on) {
    settings.updateSetting(SETTING, Boolean.toString(on));
    if (!on) {
      latest = Optional.empty();
      nextCheck = Instant.EPOCH;
    }
  }

  /**
   * The state for the SPA, asking GitHub first if the last answer is too old.
   *
   * @param refresh ask GitHub now ("Jetzt prüfen"), unless it was asked less than {@link
   *     #MIN_INTERVAL} ago (then the last answer or failure is returned)
   * @return {@code current}, {@code enabled}, {@code configurable}, and while enabled {@code
   *     latest}, {@code available}, {@code releaseUrl}, {@code checkedAt}, {@code failed}
   */
  public synchronized Map<String, Object> state(boolean refresh) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("current", version.version());
    body.put("configurable", configurable());
    boolean on = enabled();
    body.put("enabled", on);
    if (!on) {
      return body;
    }
    Instant now = clock.instant();
    boolean mayAsk = !now.isBefore(lastAttempt.plus(MIN_INTERVAL));
    if (mayAsk && (refresh || now.isAfter(nextCheck))) {
      ask(now);
    }
    body.put("failed", latest.isEmpty());
    latest.ifPresent(
        known -> {
          body.put("latest", known.version());
          body.put("releaseUrl", known.url());
          body.put("checkedAt", known.checkedAt().toString());
          body.put("available", Versions.newer(known.version(), version.version()));
        });
    return body;
  }

  private void ask(Instant now) {
    lastAttempt = now;
    try {
      HttpRequest request =
          HttpRequest.newBuilder(url)
              .timeout(TIMEOUT)
              .header("Accept", "application/vnd.github+json")
              .header("User-Agent", "Billery")
              .GET()
              .build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        throw new IOException("HTTP " + response.statusCode());
      }
      JsonNode release = JSON.readTree(response.body());
      String tag = release.path("tag_name").asText("");
      String page = release.path("html_url").asText("");
      if (!Versions.isVersion(tag) || !page.startsWith("https://github.com/")) {
        throw new IOException("unexpected answer: tag '" + tag + "'");
      }
      latest = Optional.of(new Latest(Versions.strip(tag), page, now));
      nextCheck = now.plus(FRESH);
    } catch (IOException e) {
      LOGGER.log(Level.INFO, "Update check failed: {0}", e.getMessage());
      latest = Optional.empty();
      nextCheck = now.plus(RETRY_AFTER);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      latest = Optional.empty();
      nextCheck = now.plus(RETRY_AFTER);
    }
  }
}
