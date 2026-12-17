package de.billery.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The rules of {@code docs/reference/error-responses.md}, checked in the source: no error answer
 * without a coded body, 5xx only where the page explains it. A new site fails here; it either
 * throws a coded exception instead, or gets a row on the page and an entry below.
 */
class ErrorResponseRulesTest {

  private static final List<Path> SOURCES =
      List.of(Path.of("src/main/java"), Path.of("src/saas/java"));
  private static final Path PAGE = Path.of("../docs/reference/error-responses.md");

  /** An error answer built without a body. */
  private static final Pattern BODYLESS =
      Pattern.compile(
          "(notFound|badRequest|internalServerError|unprocessableEntity)\\(\\)\\s*\\.build\\(\\)"
              + "|status\\(\\s*(HttpStatus\\.(?!OK|CREATED|ACCEPTED|NO_CONTENT)[A-Z_]+|[45]\\d\\d)\\s*\\)"
              + "\\s*\\.build\\(\\)"
              + "|setStatus\\(\\s*HttpServletResponse\\.SC_(?!OK)[A-Z_]+\\s*\\)");

  /** A 5xx answer. */
  private static final Pattern SERVER_ERROR =
      Pattern.compile(
          "internalServerError\\(\\)|INTERNAL_SERVER_ERROR|BAD_GATEWAY|SERVICE_UNAVAILABLE"
              + "|GATEWAY_TIMEOUT|SC_INTERNAL_SERVER_ERROR|SC_SERVICE_UNAVAILABLE|SC_BAD_GATEWAY");

  /** Where an error answer may go without a coded body, and why. */
  private static final Map<String, String> BODYLESS_ALLOWED =
      Map.of(
          "saas/api/UploadController.java", "answers <img> requests, which no script reads",
          "desktop/RestorePendingFilter.java", "interrupted while the app restarts");

  /** Where a 5xx answer is built; each one's code has a row on the page. */
  private static final Set<String> SERVER_ERROR_SITES =
      Set.of(
          "api/FailureExceptionHandler.java",
          "api/ApiExceptionHandler.java", // send.notRecorded 500, mail 502
          "api/controller/FileUploadController.java", // upload.failed 500 (local disk)
          "desktop/DesktopBackupController.java", // backup.writeFailed 500
          "api/controller/DemoFeedbackController.java", // feedback.failed 502
          "api/controller/HealthController.java", // readiness probe, not an API answer
          "desktop/RestorePendingFilter.java",
          "saas/api/SaasFeedbackController.java", // feedback.failed 502/503
          "saas/api/UploadController.java");

  /** The codes of the 5xx answers, each with a row on the page. */
  private static final List<String> SERVER_ERROR_CODES =
      List.of(
          "server.unexpected",
          "database.failed",
          "server.databaseUnavailable",
          "server.storageRefused",
          "server.storageUnavailable",
          "upload.failed",
          "backup.writeFailed",
          "send.notRecorded",
          "feedback.failed");

  @Test
  void everyErrorAnswerCarriesACodedBody() throws IOException {
    List<String> found = new ArrayList<>();
    forEachSource(
        (file, source) -> {
          if (BODYLESS_ALLOWED.containsKey(file)) {
            return;
          }
          Matcher m = BODYLESS.matcher(source);
          while (m.find()) {
            found.add(file + ": " + m.group());
          }
        });
    assertEquals(
        List.of(),
        found,
        "throw ApiException / a coded exception, or write ErrorBody (error-responses.md)");
  }

  @Test
  void serverErrorsAreAnsweredOnlyWhereThePageExplainsThem() throws IOException {
    List<String> found = new ArrayList<>();
    forEachSource(
        (file, source) -> {
          if (!SERVER_ERROR_SITES.contains(file) && SERVER_ERROR.matcher(source).find()) {
            found.add(file);
          }
        });
    assertEquals(
        List.of(),
        found,
        "a new 5xx answer: is it really the server's fault (500) or a dependency's (502 / 503)?"
            + " Add its code to error-responses.md and its site here");
  }

  @Test
  void thePageListsEveryServerErrorCode() throws IOException {
    String page = Files.readString(PAGE, StandardCharsets.UTF_8);
    for (String code : SERVER_ERROR_CODES) {
      assertTrue(page.contains("`" + code + "`"), code + " missing in error-responses.md");
    }
  }

  @FunctionalInterface
  private interface SourceVisitor {
    void visit(String file, String source);
  }

  private static void forEachSource(SourceVisitor visitor) throws IOException {
    for (Path root : SOURCES) {
      if (!Files.isDirectory(root)) {
        continue;
      }
      try (Stream<Path> files = Files.walk(root)) {
        for (Path path : files.filter(p -> p.toString().endsWith(".java")).toList()) {
          String relative =
              root.relativize(path).toString().replace('\\', '/').replaceFirst("^de/billery/", "");
          visitor.visit(relative, Files.readString(path, StandardCharsets.UTF_8));
        }
      }
    }
  }
}
