package de.billery.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.portability.CompanyImportTestAccess;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An extension is never a path: a stored file stays inside the upload directory. */
class FileStorageExtensionTest {

  @TempDir Path uploads;

  @Test
  void aPathAsExtensionIsRefusedAndNothingLeavesTheDirectory() throws IOException {
    LocalFileStorage storage = new LocalFileStorage(uploads.resolve("files"));
    for (String bad : new String[] {"png/../../evil", "..", "", "a.b", "x".repeat(11), null}) {
      assertThrows(IllegalArgumentException.class, () -> storage.save(new byte[] {1}, bad), bad);
    }
    try (Stream<Path> files = Files.walk(uploads)) {
      assertEquals(0, files.filter(Files::isRegularFile).count(), "nothing was written anywhere");
    }
    assertTrue(storage.save(new byte[] {1}, "png").endsWith(".png"));
  }

  @Test
  void theImportStoresAFileWithAStrangeNameAsBin() {
    assertEquals("png", CompanyImportTestAccess.extensionOf("logo.PNG"));
    assertEquals("bin", CompanyImportTestAccess.extensionOf("../../x/evil.sh/../y"));
    assertEquals("bin", CompanyImportTestAccess.extensionOf("ohne-endung"));
  }
}
