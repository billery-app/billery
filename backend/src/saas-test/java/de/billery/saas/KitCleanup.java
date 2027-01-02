package de.billery.saas;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The removal of an {@link NtfyKit} copy: every step runs even if an earlier one failed or the
 * thread was interrupted, and all steps together share one short limit ({@link #LIMIT}),
 * independent of the test class's deadline. A process still running at the limit or at an
 * interruption is killed together with its child processes. Afterwards no container, volume or
 * network of the Compose project may be left; {@link #finish()} throws every problem at once and
 * only then restores the interrupt flag.
 */
final class KitCleanup {
  /** One step; returns {@code null} when it succeeded, otherwise what went wrong. */
  interface Step {
    String run() throws Exception;
  }

  static final Duration LIMIT = Duration.ofSeconds(30);
  private final String docker;
  private final String project;
  private final String container;
  private final Instant deadline = Instant.now().plus(LIMIT);
  private final List<String> problems = new ArrayList<>();
  private final List<Throwable> thrown = new ArrayList<>();
  private boolean interrupted;

  /** Starts the clock of the whole cleanup; an interrupt already pending is kept for the end. */
  KitCleanup(String docker, String project, String container) {
    this.docker = docker;
    this.project = project;
    this.container = container;
    this.interrupted = Thread.interrupted();
  }

  /** Runs one step and records its failure instead of stopping. */
  void step(String name, Step step) {
    try {
      String problem = step.run();
      if (problem != null) {
        problems.add(name + ": " + problem);
      }
    } catch (InterruptedException stopped) {
      interrupted = true;
      problems.add(name + ": interrupted");
      thrown.add(stopped);
    } catch (Exception | AssertionError failed) {
      problems.add(name + ": " + failed);
      thrown.add(failed);
    }
    // The steps that follow must run, so a flag set during this step waits for finish().
    interrupted |= Thread.interrupted();
  }

  /** Kills the process and every process it started, and waits briefly for their end. */
  static void kill(Process process) {
    List<ProcessHandle> children = process.descendants().toList();
    children.forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    boolean stopped = false;
    while (process.isAlive() && System.nanoTime() < until) {
      try {
        process.waitFor(100, TimeUnit.MILLISECONDS);
      } catch (InterruptedException again) {
        stopped = true;
      }
    }
    children.forEach(ProcessHandle::destroyForcibly);
    if (stopped) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Runs a command within what is left of the common limit; {@code null} when it ended with exit
   * code 0, otherwise its output. On an interruption the process tree is killed first.
   */
  String exec(Path dir, List<String> command, boolean output)
      throws IOException, InterruptedException {
    Duration left = Duration.between(Instant.now(), deadline);
    if (left.isNegative() || left.isZero()) {
      return String.join(" ", command) + ": not run, the cleanup limit of " + LIMIT + " is used up";
    }
    Path text = Files.createTempFile("ntfy-kit-cleanup", ".txt");
    try {
      // Argument list without a shell; every argument comes from the tests, never from user input.
      /* nosemgrep: java.lang.security.audit.command-injection-process-builder.command-injection-process-builder */
      ProcessBuilder builder = new ProcessBuilder(command);
      builder
          .directory(dir == null || !Files.isDirectory(dir) ? null : dir.toFile())
          .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
          .redirectOutput(text.toFile());
      if (output) {
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
      } else {
        builder.redirectErrorStream(true);
      }
      Process process = builder.start();
      try {
        if (!process.waitFor(left.toMillis(), TimeUnit.MILLISECONDS)) {
          kill(process);
          return String.join(" ", command) + ": killed at the cleanup limit of " + LIMIT;
        }
      } catch (InterruptedException stopped) {
        kill(process);
        throw stopped;
      }
      String printed = Files.readString(text, StandardCharsets.UTF_8);
      if (output) {
        return process.exitValue() == 0 ? printed.strip() : null;
      }
      return process.exitValue() == 0 ? null : "exit " + process.exitValue() + ": " + printed;
    } finally {
      Files.deleteIfExists(text);
    }
  }

  /** Runs {@code docker} with the arguments; {@code null} when it succeeded. */
  String docker(String... arguments) throws IOException, InterruptedException {
    List<String> command = new ArrayList<>(List.of(docker));
    command.addAll(List.of(arguments));
    return exec(null, command, false);
  }

  /** What {@code docker} prints for the arguments; {@code null} when it failed. */
  private String list(String... arguments) throws IOException, InterruptedException {
    List<String> command = new ArrayList<>(List.of(docker));
    command.addAll(List.of(arguments));
    return exec(null, command, true);
  }

  /** Verifies that container, volumes and networks of the project are gone. */
  void verifyGone() {
    String label = "label=com.docker.compose.project=" + project;
    step("no container left", () -> empty(list("ps", "-aq", "--filter", label)));
    step(
        "no container " + container,
        () -> empty(list("ps", "-aq", "--filter", "name=^/" + container + "$")));
    step("no volume left", () -> empty(list("volume", "ls", "-q", "--filter", label)));
    step("no network left", () -> empty(list("network", "ls", "-q", "--filter", label)));
  }

  private static String empty(String listed) {
    if (listed == null) {
      return "docker could not list it";
    }
    return listed.isEmpty() ? null : "still there: " + listed.replace('\n', ' ');
  }

  /** Deletes one folder with everything in it. */
  static String delete(Path folder) throws IOException {
    if (Files.exists(folder)) {
      try (Stream<Path> files = Files.walk(folder)) {
        for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
          Files.deleteIfExists(file);
        }
      }
    }
    return null;
  }

  /** Throws every recorded problem at once; restores an interruption as the very last thing. */
  void finish() throws IOException {
    try {
      if (!problems.isEmpty()) {
        IOException failure = new IOException("cleanup of the kit copy failed: " + problems);
        thrown.forEach(failure::addSuppressed);
        throw failure;
      }
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
