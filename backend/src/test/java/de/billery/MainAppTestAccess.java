package de.billery;

import java.io.IOException;

/** Lets tests in other packages run the startup sequence of {@link MainApp}. */
public final class MainAppTestAccess {

  private MainAppTestAccess() {}

  /**
   * Runs {@link MainApp#prepareDatabase()} against the database {@code Database} is set to.
   *
   * @throws IOException if the schema resource cannot be read
   */
  public static void prepareDatabase() throws IOException {
    MainApp.prepareDatabase();
  }
}
