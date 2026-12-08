package de.billery.document;

/**
 * The stages of a dunning (#70), stored as {@code invoice.dunning_stage}. A stage may be skipped (a
 * first dunning may be the 1. Mahnung), but never repeated or lowered for the same invoice.
 */
public enum DunningStage {
  /** Friendly payment reminder. */
  REMINDER(0, "Zahlungserinnerung", "Zahlungserinnerung"),
  /** First formal dunning letter. */
  FIRST(1, "1. Mahnung", "1_Mahnung"),
  /** Second and last dunning letter of the app. */
  SECOND(2, "2. Mahnung", "2_Mahnung");

  private final int storedLevel;
  private final String printedTitle;
  private final String fileName;

  DunningStage(int level, String title, String fileLabel) {
    this.storedLevel = level;
    this.printedTitle = title;
    this.fileName = fileLabel;
  }

  /**
   * @return the stored level (0, 1 or 2)
   */
  public int level() {
    return storedLevel;
  }

  /**
   * @return the German title printed on the letter, e.g. "1. Mahnung" ({@code {{mahnstufe}}})
   */
  public String title() {
    return printedTitle;
  }

  /**
   * @return the title as it starts the PDF's file name, e.g. "1_Mahnung"
   */
  public String fileLabel() {
    return fileName;
  }

  /**
   * Finds the stage of a stored level.
   *
   * @param level the level
   * @return the stage, or {@code null} for an unknown level
   */
  public static DunningStage fromLevel(int level) {
    for (DunningStage stage : values()) {
      if (stage.storedLevel == level) {
        return stage;
      }
    }
    return null;
  }
}
