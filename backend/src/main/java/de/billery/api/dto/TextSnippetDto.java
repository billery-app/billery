package de.billery.api.dto;

/**
 * A company text snippet. The four flags select the fields whose picker offers it. The id comes
 * from the database, and the text retains its placeholders until insertion.
 */
public record TextSnippetDto(
    Integer id,
    String name,
    String text,
    Boolean documentNotes,
    Boolean lineDescription,
    Boolean freeText,
    Boolean mail) {

  /** A field omitted in the request is not selected. */
  public TextSnippetDto {
    documentNotes = Boolean.TRUE.equals(documentNotes);
    lineDescription = Boolean.TRUE.equals(lineDescription);
    freeText = Boolean.TRUE.equals(freeText);
    mail = Boolean.TRUE.equals(mail);
  }

  /**
   * Returns the stored form with the database id and a trimmed name, preserving spacing in text.
   */
  public TextSnippetDto storedAs(int key) {
    return new TextSnippetDto(
        key, name.strip(), text, documentNotes, lineDescription, freeText, mail);
  }
}
