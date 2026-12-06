package de.billery.desktop;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A folder the desktop app writes an export into (GoBD export, company export): the window has no
 * download folder of its own. The ZIP is written into a temporary file of its own and renamed when
 * it is complete, so a cut-off export never lies in the folder under the final name; an existing
 * file, or one a link points to, is never overwritten (the next free name {@code … (2).zip} is
 * used).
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
    return freeName(folder, name, ".zip");
  }

  /**
   * @param folder the folder
   * @param name the file name without its extension
   * @param extension e.g. {@code .zip}
   * @return {@code name.ext}, or {@code name (2).ext} … when that exists already (also when a link
   *     of that name points nowhere)
   */
  static Path freeName(Path folder, String name, String extension) {
    Path candidate = folder.resolve(name + extension);
    for (int n = 2; Files.exists(candidate, LinkOption.NOFOLLOW_LINKS); n++) {
      candidate = folder.resolve(name + " (" + n + ")" + extension);
    }
    return candidate;
  }

  /**
   * Writes the export into a new temporary file and gives it its final name only when it is
   * complete. The temporary file gets a random name and is created exclusively ({@code
   * createTempFile}: never an existing file, never through a symbolic link someone put into the
   * folder); the final move never replaces a file (a name taken in the meantime moves on to the
   * next free one).
   *
   * @param folder the folder
   * @param name the file name without {@code .zip}
   * @param content writes the ZIP
   * @return the written file
   * @throws IOException if writing fails (the partial file is removed)
   */
  static Path write(Path folder, String name, Content content) throws IOException {
    return write(folder, name, ".zip", content);
  }

  /**
   * As {@link #write(Path, String, Content)}, with another extension (an encrypted export).
   *
   * @param folder the folder
   * @param name the file name without its extension
   * @param extension e.g. {@code .enc}
   * @param content writes the file
   * @return the written file
   * @throws IOException if writing fails
   */
  static Path write(Path folder, String name, String extension, Content content)
      throws IOException {
    Path partial = Files.createTempFile(folder, ".billery-export-", ".zip.part");
    boolean complete = false;
    try {
      try (OutputStream out = Files.newOutputStream(partial, LinkOption.NOFOLLOW_LINKS)) {
        content.writeTo(out);
      }
      Path target = moveToFreeName(partial, folder, name, extension);
      complete = true;
      return target;
    } finally {
      if (!complete) {
        Files.deleteIfExists(partial);
      }
    }
  }

  /** Moves the finished file to the first free name; a name taken meanwhile is skipped. */
  private static Path moveToFreeName(Path partial, Path folder, String name, String extension)
      throws IOException {
    for (int attempt = 0; ; attempt++) {
      Path target = freeName(folder, name, extension);
      try {
        // no REPLACE_EXISTING and no ATOMIC_MOVE (which may replace an existing file on POSIX)
        return Files.move(partial, target);
      } catch (FileAlreadyExistsException e) {
        if (attempt >= 100) {
          throw e;
        }
      }
    }
  }
}
