package de.billery.portability;

/** Lets tests in other packages reach package-private helpers of the import. */
public final class CompanyImportTestAccess {

  private CompanyImportTestAccess() {}

  /**
   * @param name an exported file name
   * @return the extension the import stores it with
   */
  public static String extensionOf(String name) {
    return CompanyImportService.extensionOf(name);
  }
}
