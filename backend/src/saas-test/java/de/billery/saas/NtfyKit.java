package de.billery.saas;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * A private copy of the SaaS deploy kit ({@code deploy/saas}) in a temporary folder, whose ntfy
 * service runs under its own Compose project, container name and free loopback port. Every process
 * of the copy finds a {@code docker} wrapper first in its {@code PATH} that reports the containers
 * {@code billery-saas-db} and {@code billery-saas-backend} as missing, so a real deployment on the
 * same host is never touched. {@link #close()} removes container, volumes, network and folders.
 *
 * <p>The copy's {@code .env} carries values generated per run for the variables the compose file
 * requires, plus {@code NTFY_PORT}, {@code NTFY_CONTAINER_NAME} and {@code COMPOSE_PROJECT_NAME}.
 * Every step is bounded by its own limit and by the deadline shared by the test class.
 */
final class NtfyKit implements AutoCloseable {
  static final Path SOURCE = Path.of("../deploy/saas").toAbsolutePath().normalize();
  static final List<String> DEPLOYMENT = List.of("billery-saas-db", "billery-saas-backend");
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

  final Path dir;
  final String project;
  final String container;
  final int port;
  private final Path tools;
  private final String docker;
  private final Instant deadline;
  private final List<String> composeFiles = new ArrayList<>(List.of("docker-compose.yml"));

  /** What a process printed and how it ended ({@code -1}: stopped at its limit). */
  record Run(int exit, String out, String err) {
    String all() {
      return out + "\n" + err;
    }
  }

  /** An HTTP answer of ntfy. */
  record Answer(int status, String body) {}

  private NtfyKit(Path dir, Path tools, String project, int port, Instant deadline) {
    this.dir = dir;
    this.tools = tools;
    this.project = project;
    this.container = project + "-ntfy";
    this.port = port;
    this.deadline = deadline;
    this.docker = realDocker();
  }

  /**
   * Copies the kit and writes its {@code .env}; {@code extra} values win over the defaults. Without
   * {@code ntfy} the {@code .env} holds no variable whose name contains {@code NTFY}.
   */
  static NtfyKit copy(String label, Map<String, String> extra, Instant deadline, boolean ntfy)
      throws IOException {
    Path dir = Files.createTempDirectory("billery-ntfy-kit");
    Path tools = Files.createTempDirectory("billery-ntfy-tools");
    try (Stream<Path> files = Files.walk(SOURCE)) {
      for (Path file : files.toList()) {
        Path target = dir.resolve(SOURCE.relativize(file).toString());
        if (Files.isDirectory(file)) {
          Files.createDirectories(target);
        } else if (!".env".equals(file.getFileName().toString())) {
          Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
        }
      }
    }
    NtfyKit kit =
        new NtfyKit(dir, tools, "billery-test-" + label + "-" + hex(4), freePort(), deadline);
    kit.writeWrapper();
    Map<String, String> values = new LinkedHashMap<>();
    values.put("BILLERY_VERSION", "0.0.0");
    values.put("BILLERY_SECURITY_ISSUERS", "https://idp.invalid/");
    values.put("BILLERY_SECURITY_AUDIENCE", "billery");
    values.put("BILLERY_OIDC_CLIENT_ID", "billery");
    for (String key : List.of("POSTGRES_ADMIN_PASSWORD", "DB_MIGRATION_PASSWORD", "DB_PASSWORD")) {
      values.put(key, hex(24));
    }
    values.put("BILLERY_FILES_SECRET", hex(32));
    // Nothing listens there, so the public URL checks of check.sh end at once.
    values.put("APP_PORT", String.valueOf(freePort()));
    if (ntfy) {
      values.put("NTFY_PORT", String.valueOf(kit.port));
      values.put("NTFY_CONTAINER_NAME", kit.container);
    }
    values.put("COMPOSE_PROJECT_NAME", kit.project);
    values.putAll(extra);
    StringBuilder env = new StringBuilder();
    for (String line : Files.readAllLines(SOURCE.resolve(".env.example"))) {
      String key = line.contains("=") && !line.startsWith("#") ? line.split("=", 2)[0] : null;
      if (key != null && !ntfy && key.contains("NTFY")) {
        continue;
      }
      env.append(key != null && values.containsKey(key) ? key + "=" + values.remove(key) : line)
          .append('\n');
    }
    values.forEach((key, value) -> env.append(key).append('=').append(value).append('\n'));
    Files.writeString(dir.resolve(".env"), env);
    return kit;
  }

  /** Writes the {@code docker} wrapper that hides the containers of a real deployment. */
  private void writeWrapper() throws IOException {
    Path wrapper = tools.resolve("docker");
    Files.writeString(
        wrapper,
        "#!/bin/sh\nfor a in \"$@\"; do\n  case \"$a\" in\n    "
            + String.join("|", DEPLOYMENT)
            + ")\n      echo \"$a\" >> '"
            + tools.resolve("blocked.log")
            + "'\n      echo \"Error: No such object: $a\" >&2\n      exit 1 ;;\n  esac\ndone\n"
            + "exec '"
            + docker
            + "' \"$@\"\n");
    Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
  }

  /** The names the wrapper refused so far. */
  String blocked() throws IOException {
    Path log = tools.resolve("blocked.log");
    return Files.exists(log) ? Files.readString(log) : "";
  }

  private static String realDocker() {
    for (String folder : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
      Path candidate = Path.of(folder, "docker");
      if (!folder.isEmpty() && Files.isExecutable(candidate)) {
        return candidate.toString();
      }
    }
    return "docker";
  }

  /** Adds a compose override file (e.g. a deliberately wrong port binding). */
  void override(String yaml) throws IOException {
    Files.writeString(dir.resolve("override.test.yml"), yaml);
    composeFiles.add("override.test.yml");
  }

  /** Sets one value in the copy's {@code .env}, in place, keeping the file's mode. */
  void set(String key, String value) throws IOException {
    List<String> lines = new ArrayList<>();
    boolean found = false;
    for (String line : Files.readAllLines(dir.resolve(".env"))) {
      boolean match = line.startsWith(key + "=");
      lines.add(match ? key + "=" + value : line);
      found |= match;
    }
    if (!found) {
      lines.add(key + "=" + value);
    }
    Files.write(dir.resolve(".env"), lines);
  }

  /** Runs {@code docker compose} on this copy with its own project name. */
  Run compose(Duration limit, String... arguments) throws IOException, InterruptedException {
    List<String> command = new ArrayList<>(List.of(docker, "compose", "-p", project));
    for (String file : composeFiles) {
      command.add("-f");
      command.add(file);
    }
    command.addAll(List.of(arguments));
    return run(limit, command);
  }

  /** Starts (or, after a fault, recreates) the ntfy service and waits until it is healthy. */
  Run up(boolean recreate) throws IOException, InterruptedException {
    List<String> arguments =
        new ArrayList<>(List.of("--profile", "ntfy", "up", "-d", "--wait", "--wait-timeout", "30"));
    if (recreate) {
      arguments.add("--force-recreate");
    }
    arguments.add("ntfy");
    return compose(Duration.ofSeconds(40), arguments.toArray(String[]::new));
  }

  /** Runs the kit's {@code setup-ntfy.sh} without arguments and without input. */
  Run setup() throws IOException, InterruptedException {
    return run(Duration.ofSeconds(30), List.of("bash", "./setup-ntfy.sh"));
  }

  /** Runs a command in the copy, without stdin, the wrapper first in its {@code PATH}. */
  Run run(Duration limit, List<String> command) throws IOException, InterruptedException {
    return run(limit, command, Map.of());
  }

  /**
   * Like {@link #run(Duration, List)}, with further environment variables; at the limit the process
   * is killed together with its child processes.
   */
  Run run(Duration limit, List<String> command, Map<String, String> extra)
      throws IOException, InterruptedException {
    long seconds =
        Math.min(limit.toSeconds(), Duration.between(Instant.now(), deadline).toSeconds());
    if (seconds <= 0) {
      return new Run(-1, "", "the time limit of the test class is used up");
    }
    Path out = Files.createTempFile("ntfy-kit-out", ".txt");
    Path err = Files.createTempFile("ntfy-kit-err", ".txt");
    try {
      // Argument list without a shell; every argument comes from the tests, never from user input.
      /* nosemgrep: java.lang.security.audit.command-injection-process-builder.command-injection-process-builder */
      ProcessBuilder builder = new ProcessBuilder(command);
      builder
          .directory(dir.toFile())
          .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
          .redirectOutput(out.toFile())
          .redirectError(err.toFile());
      Map<String, String> environment = builder.environment();
      environment.keySet().removeIf(k -> k.contains("NTFY") || k.startsWith("COMPOSE_"));
      environment.keySet().removeAll(List.of("BILLERY_TOKEN", "BILLERY_TENANT", "BASE_URL"));
      environment.put("COMPOSE_PROJECT_NAME", project);
      environment.put("PATH", tools + File.pathSeparator + environment.getOrDefault("PATH", ""));
      environment.putAll(extra);
      Process process = builder.start();
      int exit = -1;
      try {
        if (process.waitFor(seconds, TimeUnit.SECONDS)) {
          exit = process.exitValue();
        } else {
          KitCleanup.kill(process);
        }
      } catch (InterruptedException stopped) {
        KitCleanup.kill(process);
        throw stopped;
      }
      return new Run(
          exit,
          Files.readString(out, StandardCharsets.UTF_8),
          Files.readString(err, StandardCharsets.UTF_8));
    } finally {
      Files.deleteIfExists(out);
      Files.deleteIfExists(err);
    }
  }

  /** The values of the copy's {@code .env}, the last assignment of a key winning. */
  Map<String, String> env() throws IOException {
    Map<String, String> values = new LinkedHashMap<>();
    for (String line : Files.readAllLines(dir.resolve(".env"))) {
      if (line.matches("[A-Z_][A-Z0-9_]*=.*")) {
        String[] pair = line.split("=", 2);
        values.put(pair[0], pair[1].strip());
      }
    }
    return values;
  }

  /** Sends a request to ntfy on the loopback port; {@code auth} is a full header or null. */
  Answer http(String method, String path, String auth, String body)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(5))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (auth != null) {
      request.header("Authorization", auth);
    }
    HttpResponse<String> response =
        HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    return new Answer(response.statusCode(), response.body());
  }

  static String bearer(String token) {
    return "Bearer " + token;
  }

  static String basic(String user, String password) {
    return "Basic "
        + Base64.getEncoder()
            .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
  }

  /** A random lower-case hex string of {@code bytes} random bytes. */
  static String hex(int bytes) {
    byte[] value = new byte[bytes];
    RANDOM.nextBytes(value);
    return HexFormat.of().formatHex(value);
  }

  private static int freePort() throws IOException {
    // Only finds a free loopback port; nothing is ever sent over this socket.
    // nosemgrep: java.lang.security.audit.crypto.unencrypted-socket.unencrypted-socket
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }

  /**
   * Runs every cleanup step within one common limit, even after a failure or an interruption, then
   * verifies that no container, volume or network of the project is left (see {@link KitCleanup}).
   */
  @Override
  public void close() throws IOException {
    KitCleanup cleanup = new KitCleanup(docker, project, container);
    List<String> down = new ArrayList<>(List.of(docker, "compose", "-p", project));
    for (String file : composeFiles) {
      down.add("-f");
      down.add(file);
    }
    down.addAll(List.of("--profile", "ntfy", "down", "-v", "--remove-orphans", "--timeout", "5"));
    cleanup.step("compose down", () -> cleanup.exec(dir, down, false));
    cleanup.step("docker rm", () -> cleanup.docker("rm", "-f", "-v", container));
    cleanup.step("folder " + dir, () -> KitCleanup.delete(dir));
    cleanup.step("folder " + tools, () -> KitCleanup.delete(tools));
    cleanup.verifyGone();
    cleanup.finish();
  }
}
