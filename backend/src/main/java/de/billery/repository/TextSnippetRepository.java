package de.billery.repository;

import de.billery.api.dto.TextSnippetDto;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

/** Company snippets. Each write is a single statement, including the existence check. */
@Repository
public class TextSnippetRepository extends BaseRepository {
  private final JdbcClient jdbc;

  /** Uses the shared connection and the active company's database permissions. */
  public TextSnippetRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /** One page, optionally restricted to an insertion field. Column names are fixed here. */
  public List<TextSnippetDto> page(String location, int offset, int limit) {
    String filter =
        switch (location) {
          case "documentNotes" -> " WHERE document_notes = 1";
          case "lineDescription" -> " WHERE line_description = 1";
          case "freeText" -> " WHERE free_text = 1";
          case "mail" -> " WHERE mail = 1";
          case "" -> "";
          default -> throw new IllegalArgumentException(location);
        };
    return run(
        "list text snippets",
        () ->
            jdbc.sql(
                    "SELECT id, name, body, document_notes, line_description, free_text, mail FROM text_snippet"
                        + filter
                        + " ORDER BY LOWER(name), id LIMIT :limit OFFSET :offset")
                .param("limit", limit)
                .param("offset", offset)
                .query(
                    (rs, row) ->
                        new TextSnippetDto(
                            rs.getInt("id"),
                            rs.getString("name"),
                            rs.getString("body"),
                            rs.getBoolean("document_notes"),
                            rs.getBoolean("line_description"),
                            rs.getBoolean("free_text"),
                            rs.getBoolean("mail")))
                .list());
  }

  /** Adds a snippet and returns its generated id with the stored fields. */
  public TextSnippetDto create(TextSnippetDto snippet) {
    return run(
        "create text snippet",
        () -> {
          GeneratedKeyHolder keys = new GeneratedKeyHolder();
          bind(
                  jdbc.sql(
                      """
                      INSERT INTO text_snippet (name, body, document_notes, line_description, free_text, mail)
                      VALUES (:name, :body, :notes, :description, :free, :mail)
                      """),
                  snippet)
              .update(keys);
          return snippet.storedAs(generatedId(keys));
        });
  }

  /** Returns false if the id is absent in this company. */
  public boolean update(int id, TextSnippetDto snippet) {
    return run(
        "update text snippet",
        () ->
            bind(
                        jdbc.sql(
                            """
                            UPDATE text_snippet SET name=:name, body=:body, document_notes=:notes,
                                line_description=:description, free_text=:free, mail=:mail WHERE id=:id
                            """),
                        snippet)
                    .param("id", id)
                    .update()
                == 1);
  }

  private static JdbcClient.StatementSpec bind(
      JdbcClient.StatementSpec sql, TextSnippetDto snippet) {
    return sql.param("name", snippet.name().strip())
        .param("body", snippet.text())
        .param("notes", snippet.documentNotes() ? 1 : 0)
        .param("description", snippet.lineDescription() ? 1 : 0)
        .param("free", snippet.freeText() ? 1 : 0)
        .param("mail", snippet.mail() ? 1 : 0);
  }

  /** Deletes only the reusable source. Inserted copies have no link to this row. */
  public boolean delete(int id) {
    return run(
        "delete text snippet",
        () -> jdbc.sql("DELETE FROM text_snippet WHERE id=:id").param("id", id).update() == 1);
  }
}
