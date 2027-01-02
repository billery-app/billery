package de.billery.saas;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A recording HTTP proxy on loopback (JDK {@link HttpServer}) between a script and the test
 * application: every request is recorded with method, path and body and, depending on the {@link
 * Mode}, forwarded to the application. Only {@code POST /api/feedback} is ever answered differently
 * from the application; every other request is forwarded unchanged. {@code Origin} and {@code
 * Referer} naming the proxy are rewritten to the application, as a reverse proxy in front of it
 * would present them.
 */
final class RecordingProxy implements AutoCloseable {
  private static final Set<String> SKIPPED =
      Set.of("host", "connection", "content-length", "expect", "upgrade", "transfer-encoding");
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

  /** How {@code POST /api/feedback} is treated. */
  enum Mode {
    /** Forwarded; the application's answer is passed back. */
    FORWARD,
    /** Answered with 204 without forwarding: nothing reaches the application. */
    ANSWER_204_WITHOUT_FORWARDING,
    /** Forwarded, so the application delivers, but answered with 503. */
    FORWARD_THEN_503
  }

  /** One request the proxy received. */
  record Request(String method, String path, String body) {}

  private final HttpServer server;
  private final String target;
  private final List<Request> requests = new CopyOnWriteArrayList<>();
  private volatile Mode mode = Mode.FORWARD;

  /** Starts the proxy on a free loopback port in front of {@code target} (scheme, host, port). */
  RecordingProxy(String target) throws IOException {
    this.target = target;
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", this::handle);
    server.start();
  }

  /** The base URL of the proxy, to be passed as {@code BASE_URL}. */
  String base() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  /** Sets the treatment of the next feedback requests and forgets the recorded requests. */
  void reset(Mode next) {
    mode = next;
    requests.clear();
  }

  /** The requests recorded since the last {@link #reset(Mode)}. */
  List<Request> requests() {
    return List.copyOf(requests);
  }

  /** The recorded {@code POST /api/feedback} requests. */
  List<Request> feedbackPosts() {
    return requests().stream()
        .filter(r -> "POST".equals(r.method()) && "/api/feedback".equals(pathOnly(r.path())))
        .toList();
  }

  private static String pathOnly(String path) {
    int query = path.indexOf('?');
    return query < 0 ? path : path.substring(0, query);
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
      String path = exchange.getRequestURI().getRawPath();
      String query = exchange.getRequestURI().getRawQuery();
      String full = query == null ? path : path + "?" + query;
      requests.add(new Request(method, full, new String(body, StandardCharsets.UTF_8)));
      boolean feedback = "POST".equals(method) && "/api/feedback".equals(path);
      Mode current = mode;
      if (feedback && current == Mode.ANSWER_204_WITHOUT_FORWARDING) {
        exchange.sendResponseHeaders(204, -1);
        return;
      }
      HttpResponse<byte[]> answer;
      try {
        answer = forward(exchange, method, full, body);
      } catch (IOException | InterruptedException | IllegalArgumentException failed) {
        if (failed instanceof InterruptedException) {
          Thread.currentThread().interrupt();
        }
        exchange.sendResponseHeaders(502, -1);
        return;
      }
      if (feedback && current == Mode.FORWARD_THEN_503) {
        exchange.sendResponseHeaders(503, -1);
        return;
      }
      answer
          .headers()
          .map()
          .forEach(
              (name, values) -> {
                if (!SKIPPED.contains(name.toLowerCase(Locale.ROOT)) && !":status".equals(name)) {
                  exchange.getResponseHeaders().put(name, values);
                }
              });
      byte[] content = answer.body();
      exchange.sendResponseHeaders(answer.statusCode(), content.length == 0 ? -1 : content.length);
      if (content.length > 0) {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(content);
        }
      }
    }
  }

  private HttpResponse<byte[]> forward(
      HttpExchange exchange, String method, String path, byte[] body)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(target + path))
            .timeout(Duration.ofSeconds(20))
            .method(
                method,
                body.length == 0
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body));
    exchange
        .getRequestHeaders()
        .forEach(
            (name, values) -> {
              String key = name.toLowerCase(Locale.ROOT);
              if (!SKIPPED.contains(key)) {
                for (String value : values) {
                  boolean named = "origin".equals(key) || "referer".equals(key);
                  request.header(
                      name,
                      named && value.startsWith(base())
                          ? target + value.substring(base().length())
                          : value);
                }
              }
            });
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
