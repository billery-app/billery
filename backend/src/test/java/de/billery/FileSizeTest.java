package de.billery;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * File-size ratchet (#84): a production source file has at most {@link #LIMIT} counted lines.
 *
 * <p>Counted are the lines with code: blank lines and comment lines ({@code //}, {@code /*}, {@code
 * *}) are not, so Javadoc never pushes a class over the limit. Read are {@code src/main/java} and
 * {@code src/saas/java}, in every build.
 *
 * <p>The classes that were larger when the ratchet came in are frozen in {@code
 * src/test/resources/file-sizes.baseline} ("lines path" per line) and may only shrink:
 *
 * <ul>
 *   <li>a file above its entry (or, without an entry, above the limit) fails: cut it along its
 *       responsibilities (a mapper, a sub-service, one renderer per block type), not into {@code
 *       FooPart1};
 *   <li>a file below its entry fails too, until the entry is lowered, so the gain is kept ({@code
 *       UPDATE_FILE_SIZE_BASELINE=1 mvn test -Dtest=FileSizeTest} rewrites the file; a file at or
 *       under the limit leaves it).
 * </ul>
 *
 * The frontend has the same rule ({@code frontend/src/fileSizes.spec.js}).
 */
class FileSizeTest {

  /** Counted lines a source file may have. */
  static final int LIMIT = 300;

  private static final Path BASELINE = Path.of("src/test/resources/file-sizes.baseline");
  private static final List<Path> ROOTS =
      List.of(Path.of("src/main/java"), Path.of("src/saas/java"));

  /**
   * Lines with code: not blank, not a comment line.
   *
   * @param source the file content
   * @return the counted lines
   */
  static int countLines(String source) {
    int count = 0;
    boolean inBlock = false;
    for (String raw : source.split("\n", -1)) {
      String line = raw.strip();
      if (inBlock) {
        inBlock = !line.contains("*/");
        continue;
      }
      if (line.isEmpty() || line.startsWith("//")) {
        continue;
      }
      if (line.startsWith("/*")) {
        inBlock = !line.contains("*/");
        continue;
      }
      count++;
    }
    return count;
  }

  @Test
  void countsCodeLinesOnly() {
    String source =
        """
        /**
         * Documentation.
         */
        package a;

        // a comment
        class A {
          String s = "/* not a comment */";
          /* one line */
        }
        """;
    assertEquals(4, countLines(source));
  }

  @Test
  void noFileAboveItsBaselineOrTheLimitAndNoStaleEntry() throws IOException {
    Map<String, Integer> actual = largeFiles();
    if (System.getenv("UPDATE_FILE_SIZE_BASELINE") != null) {
      List<String> lines = new ArrayList<>();
      actual.forEach((file, size) -> lines.add(size + " " + file));
      Files.write(BASELINE, lines, StandardCharsets.UTF_8);
      return;
    }
    Map<String, Integer> baseline = readBaseline();
    List<String> problems = new ArrayList<>();
    TreeMap<String, Integer> all = new TreeMap<>(baseline);
    all.putAll(actual);
    for (String file : all.keySet()) {
      int now = actual.getOrDefault(file, 0);
      int allowed = baseline.getOrDefault(file, LIMIT);
      if (now > allowed) {
        problems.add(
            file
                + ": "
                + now
                + " lines, allowed "
                + allowed
                + " - cut it along its responsibilities");
      } else if (baseline.containsKey(file) && now < baseline.get(file)) {
        problems.add(
            file
                + ": "
                + now
                + " lines, baseline "
                + baseline.get(file)
                + " - lower the baseline (UPDATE_FILE_SIZE_BASELINE=1)");
      }
    }
    assertEquals(List.of(), problems);
  }

  private static Map<String, Integer> largeFiles() throws IOException {
    Map<String, Integer> sizes = new TreeMap<>();
    for (Path root : ROOTS) {
      if (!Files.isDirectory(root)) {
        continue;
      }
      try (Stream<Path> files = Files.walk(root)) {
        for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
          int lines = countLines(Files.readString(file, StandardCharsets.UTF_8));
          if (lines > LIMIT) {
            sizes.put(file.toString().replace('\\', '/'), lines);
          }
        }
      }
    }
    return sizes;
  }

  private static Map<String, Integer> readBaseline() throws IOException {
    Map<String, Integer> baseline = new TreeMap<>();
    for (String line : Files.readAllLines(BASELINE, StandardCharsets.UTF_8)) {
      if (!line.isBlank()) {
        int space = line.indexOf(' ');
        baseline.put(line.substring(space + 1).strip(), Integer.parseInt(line.substring(0, space)));
      }
    }
    return baseline;
  }
}
