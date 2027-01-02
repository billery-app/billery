package de.billery.saas.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link DirectoryObjectStore}: an upload whose write fails midway leaves nothing behind (#172), so
 * a failed company import keeps no partial file. The store runs in a JVM of its own whose file size
 * limit ({@code ulimit -f}, Linux like the SaaS build) cuts every file off after 32 KB, like a disk
 * that fills up while an upload is written.
 */
class DirectoryObjectStoreTest {

  @TempDir Path dir;

  /** Runs under the limit: a plain write as control, then the store. */
  static final class LimitedWriter {

    private LimitedWriter() {}

    /** Takes the control file and the directory of the store. */
    public static void main(String[] args) {
      byte[] content = new byte[200_000];
      try {
        Files.write(Path.of(args[0]), content);
        System.out.println("control: written");
      } catch (IOException limit) {
        System.out.println("control: failed");
      }
      try {
        new DirectoryObjectStore(Path.of(args[1])).put("7/logo.png", content);
        System.out.println("store: written");
      } catch (IOException limit) {
        System.out.println("store: failed");
      }
    }
  }

  @Test
  void aWriteThatFailsMidwayLeavesNoFile172() throws Exception {
    Path control = dir.resolve("control.bin");
    Path root = Files.createDirectories(dir.resolve("files"));

    assertEquals(
        List.of("control: failed", "store: failed"), runLimited(control, root), "the limit cuts");

    assertTrue(Files.size(control) > 0, "the write broke off after a part was written");
    assertEquals(List.of(), filesBelow(root), "#172: neither a partial nor a temporary file");
  }

  @Test
  void aSuccessfulWriteStoresTheWholeContent172() throws IOException {
    byte[] content = {1, 2, 3};

    new DirectoryObjectStore(dir).put("7/logo.png", content);

    assertArrayEquals(content, Files.readAllBytes(dir.resolve("7/logo.png")));
    assertEquals(List.of("7/logo.png"), filesBelow(dir), "no temporary file left behind");
  }

  /** The lines {@link LimitedWriter} printed. */
  private static List<String> runLimited(Path control, Path root) throws Exception {
    Process process =
        new ProcessBuilder(
                "sh",
                "-c",
                "ulimit -f 64; exec \"$@\"",
                "sh",
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-XX:-UsePerfData",
                "-cp",
                classes(LimitedWriter.class) + ":" + classes(DirectoryObjectStore.class),
                LimitedWriter.class.getName(),
                control.toString(),
                root.toString())
            .redirectErrorStream(true)
            .start();
    String output =
        new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
    assertEquals(0, process.waitFor(), output);
    return output.lines().toList();
  }

  private static String classes(Class<?> type) throws URISyntaxException {
    return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
  }

  private static List<String> filesBelow(Path directory) throws IOException {
    try (Stream<Path> files = Files.walk(directory)) {
      return files
          .filter(file -> !Files.isDirectory(file))
          .map(file -> directory.relativize(file).toString())
          .sorted()
          .toList();
    }
  }
}
