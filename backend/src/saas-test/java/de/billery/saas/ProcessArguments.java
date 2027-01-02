package de.billery.saas;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Records the command line of every process on the host (containers included) while it runs, to
 * prove that no secret ever appears in process arguments.
 */
final class ProcessArguments implements AutoCloseable {
  final Set<String> seen = ConcurrentHashMap.newKeySet();
  private volatile boolean running = true;
  private final Thread thread = Thread.ofPlatform().daemon().start(this::sample);

  private void sample() {
    while (running) {
      try (Stream<Path> processes = Files.list(Path.of("/proc"))) {
        for (Path process : processes.toList()) {
          if (process.getFileName().toString().matches("\\d+")) {
            try {
              byte[] line = Files.readAllBytes(process.resolve("cmdline"));
              seen.add(new String(line, StandardCharsets.UTF_8).replace('\0', ' '));
            } catch (IOException gone) {
              // The process ended between listing and reading.
            }
          }
        }
      } catch (IOException ignored) {
        // No /proc: nothing is recorded and the assertion on the samples fails.
      }
    }
  }

  @Override
  public void close() throws InterruptedException {
    running = false;
    thread.join(5_000);
  }
}
