package de.billery.desktop;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Writing an export into a folder the user picked: complete or not at all, never over a file. */
class ExportFolderTest {

  @TempDir Path folder;
  @TempDir Path elsewhere;

  @Test
  void aLinkInTheFolderNeverRedirectsTheWrite() throws IOException {
    Path victim = elsewhere.resolve("wichtig.txt");
    Files.writeString(victim, "bleibt");
    // the name an attacker could predict before: <final name>.part
    Files.createSymbolicLink(folder.resolve("Export.zip.part"), victim);

    Path written = ExportFolder.write(folder, "Export", out -> out.write(new byte[] {1, 2, 3}));

    assertEquals("bleibt", Files.readString(victim), "the link's target is untouched");
    assertEquals(folder.resolve("Export.zip"), written);
    assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(written));
  }

  @Test
  void aFinalNameTakenByALinkIsSkipped() throws IOException {
    Path victim = elsewhere.resolve("wichtig.txt");
    Files.writeString(victim, "bleibt");
    Files.createSymbolicLink(folder.resolve("Export.zip"), victim);

    Path written = ExportFolder.write(folder, "Export", out -> out.write(new byte[] {4}));

    assertEquals("bleibt", Files.readString(victim));
    assertEquals(folder.resolve("Export (2).zip"), written);
  }

  @Test
  void aFailedExportLeavesNothingBehind() throws IOException {
    assertThrows(
        IOException.class,
        () ->
            ExportFolder.write(
                folder,
                "Export",
                out -> {
                  out.write("halb".getBytes(StandardCharsets.UTF_8));
                  throw new IOException("abgebrochen");
                }));
    try (Stream<Path> files = Files.list(folder)) {
      assertFalse(files.findAny().isPresent(), "no partial file, no final name");
    }
  }
}
