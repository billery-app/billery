package de.billery.saas.provisioning;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Publishes plain text to the operator's private SaaS ntfy topic. The topic and token stay on the
 * server. Never log the URL, the response, or exception messages that could contain either.
 */
@Service
@Profile("saas")
public class SaasFeedbackSender {
  private static final Logger LOG = LoggerFactory.getLogger(SaasFeedbackSender.class);
  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // -- explicit loopback addresses
  private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "localhost", "[::1]");

  private final HttpClient client;
  private final URI topic;
  private final String token;

  /** Without an explicit internal host, plain HTTP remains limited to loopback. */
  public SaasFeedbackSender(String url, String token) {
    this(url, token, "");
  }

  /** The demo's configuration is deliberately never a fallback. */
  @Autowired
  public SaasFeedbackSender(
      @Value("${billery.saas-feedback.ntfy:${BILLERY_SAAS_FEEDBACK_NTFY:}}") String url,
      @Value("${billery.saas-feedback.ntfy-token:${BILLERY_SAAS_FEEDBACK_NTFY_TOKEN:}}")
          String token,
      @Value(
              "${billery.saas-feedback.ntfy-internal-host:"
                  + "${BILLERY_SAAS_FEEDBACK_NTFY_INTERNAL_HOST:}}")
          String internalHost) {
    this(
        url,
        token,
        internalHost,
        HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build());
  }

  /** Allows delivery tests to supply a client without resolving the internal host. */
  SaasFeedbackSender(String url, String token, String internalHost, HttpClient client) {
    this.client = client;
    this.topic = topicUri(url.strip(), internalHost.strip());
    this.token = token.strip();
  }

  /**
   * Accept only an explicit topic, without credentials, redirects or publish options in the URL.
   */
  private static URI topicUri(String url, String internalHost) {
    try {
      URI uri = URI.create(url);
      if (uri.getHost() != null
          && uri.getPort() != 0
          && uri.getPort() <= 65_535
          && uri.getUserInfo() == null
          && uri.getQuery() == null
          && uri.getFragment() == null
          && uri.getRawPath().matches("/[A-Za-z0-9_-]+")
          && ("https".equalsIgnoreCase(uri.getScheme())
              || ("http".equalsIgnoreCase(uri.getScheme())
                  && allowsHttp(uri.getHost(), internalHost)))) {
        return uri;
      }
    } catch (IllegalArgumentException ignored) {
      // A malformed secret must not appear in startup diagnostics.
    }
    return null;
  }

  /** Require one matching DNS label and exclude decimal IPv4 addresses. */
  private static boolean allowsHttp(String host, String internalHost) {
    return LOOPBACK.contains(host)
        || (host.equalsIgnoreCase(internalHost)
            && internalHost.matches("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")
            && !internalHost.matches("[0-9]+"));
  }

  /** Whether the operator supplied a usable topic and a publish token. */
  public boolean enabled() {
    return topic != null && !token.isEmpty() && token.chars().allMatch(c -> c > 32 && c < 127);
  }

  /** Sends once. Only an affirmative HTTP response means the message was accepted. */
  SaasFeedback.Outcome publish(String text) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(topic)
            .timeout(TIMEOUT)
            .header("Content-Type", "text/plain; charset=utf-8")
            .header("Title", "Billery SaaS feedback")
            .POST(HttpRequest.BodyPublishers.ofString(text));
    if (!token.isEmpty()) {
      request.header("Authorization", "Bearer " + token);
    }
    try {
      int status =
          client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
      if (status / 100 == 2) {
        return SaasFeedback.Outcome.SENT;
      }
      LOG.warn("SaaS feedback refused (HTTP {})", status);
      return SaasFeedback.Outcome.REFUSED;
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (IOException ignored) {
      // Only record the failure, without the topic or message.
    }
    LOG.warn("SaaS feedback unavailable");
    return SaasFeedback.Outcome.UNAVAILABLE;
  }
}
