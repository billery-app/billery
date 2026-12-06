package de.billery.desktop;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * A folder the desktop app writes an export into (GoBD export, company export): the window has no
 * download folder of its own. The ZIP is written as {@code <name>.zip.part} and renamed when it is
 * complete, so a cut-off export never lies in the folder under the final name; an existing file is
 * never overwritten (the next free name {@code … (2).zip} is used).
 */
final class ExportFolder {

  /** Writes the content of one export. */
  @FunctionalInterface
  interface Content {
    /**
     * @param out the file
     * @throws IOException if writing fails
     */
    void writeTo(OutputStream out) throws IOException;
  }

  private ExportFolder() {}

  /**
   * @param directory the folder the user picked
   * @return the folder when it is absolute, exists and is writable; null otherwise
   */
  static Path folder(String directory) {
    if (directory == null || directory.isBlank()) {
      return null;
    }
    Path path = Paths.get(directory.strip());
    return path.isAbsolute() && Files.isDirectory(path) && Files.isWritable(path)
        ? path.toAbsolutePath()
        : null;
  }

  /**
   * @param folder the folder
   * @param name the file name without {@code .zip}
   * @return {@code name.zip}, or {@code name (2).zip} … when that exists already
   */
  static Path freeName(Path folder, String name) {
    Path candidate = folder.resolve(name + ".zip");
    for (int n = 2; Files.exists(candidate); n++) {
      candidate = folder.resolve(name + " (" + n + ").zip");
    }
    return candidate;
  }

  /**
   * Writes the export as {@code .part} and gives it its final name only when it is complete.
   *
   * @param folder the folder
   * @param name the file name without {@code .zip}
   * @param content writes the ZIP
   * @return the written file
   * @throws IOException if writing fails (the partial file is removed)
   */
  static Path write(Path folder, String name, Content content) throws IOException {
    Path target = freeName(folder, name);
    Path partial = target.resolveSibling(target.getFileName() + ".part");
    boolean complete = false;
    try (OutputStream out = Files.newOutputStream(partial)) {
      content.writeTo(out);
      complete = true;
    } finally {
      if (!complete) {
        Files.deleteIfExists(partial);
      }
    }
    try {
      Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(partial, target);
    }
    return target;
  }
}
