package de.billery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The path filters of {@code .github/workflows/maven.yml} choose the expensive jobs of a pull
 * request (PostgreSQL, KoSIT / veraPDF). They name packages, so a moved package silently stops a
 * job (Prüfbericht F8: {@code data/Database…}, {@code xmlgenerator/} and {@code service/} had
 * moved). Each case is a real file and the jobs a change of it must start; the file must exist, so
 * a later move fails here instead of in a skipped job.
 */
class CiPathFiltersTest {

  private static final Path ROOT = Path.of("..");

  /** relevant (build), postgres, xrechnung, in the order of the workflow. */
  private static List<Pattern> filters() throws Exception {
    String yml = Files.readString(ROOT.resolve(".github/workflows/maven.yml"));
    Matcher src = Pattern.compile("src='([^']+)'").matcher(yml);
    assertTrue(src.find(), "src= in maven.yml");
    List<Pattern> out = new ArrayList<>();
    Matcher grep = Pattern.compile("grep -qE (['\"])(.+?)\\1 <<<").matcher(yml);
    while (grep.find()) {
      out.add(Pattern.compile(grep.group(2).replace("$src", src.group(1))));
    }
    assertEquals(3, out.size(), "three path filters");
    return out;
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "backend/src/main/java/de/billery/db/DatabaseMigration.java, true, true, false",
    "backend/src/main/java/de/billery/db/SchemaMigrator.java, true, true, false",
    "backend/src/main/java/de/billery/db/DatabaseInitializer.java, true, true, false",
    "backend/src/main/java/de/billery/config/DbConfig.java, true, true, false",
    "backend/src/main/resources/scheme-h2.sql, true, true, false",
    "backend/src/main/java/de/billery/einvoice/XRechnungGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/einvoice/CiiGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/einvoice/EInvoiceService.java, true, false, true",
    "backend/src/main/java/de/billery/document/DocumentPdfService.java, true, false, true",
    "backend/src/main/java/de/billery/tax/VatCalculator.java, true, false, true",
    "backend/src/main/java/de/billery/pdf/TemplateBasedPdfGenerator.java, true, false, true",
    "backend/src/main/java/de/billery/data/Invoice.java, true, false, true",
    "backend/src/main/java/de/billery/api/controller/CustomerController.java, true, false, false",
    "frontend/src/views/InvoicesView.vue, false, false, false"
  })
  void aChangeStartsTheJobsItConcerns(
      String file, boolean build, boolean postgres, boolean xrechnung) throws Exception {
    assertTrue(Files.exists(ROOT.resolve(file)), file + " exists (moved? update the case)");
    List<Pattern> f = filters();
    assertEquals(build, f.get(0).matcher(file).find(), "build: " + file);
    assertEquals(postgres, f.get(1).matcher(file).find(), "postgres: " + file);
    assertEquals(xrechnung, f.get(2).matcher(file).find(), "xrechnung: " + file);
  }
}
