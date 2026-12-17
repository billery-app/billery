package de.billery.api.controller;

import de.billery.api.dto.TextSnippetDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.pdf.SnippetVariables;
import de.billery.repository.TextSnippetRepository;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.*;

/** Settings and field pickers share the company's paged snippet catalog. */
@RestController
@RequestMapping("/api/snippets")
public class TextSnippetController {
  private final TextSnippetRepository snippets;

  /** The repository handles reads and single-statement writes. */
  public TextSnippetController(TextSnippetRepository snippets) {
    this.snippets = snippets;
  }

  /** A page in name order. The extra row tells the picker whether a next page exists. */
  public record SnippetPage(List<TextSnippetDto> items, boolean hasNext) {}

  /** Lists all locations in settings, or only eligible snippets for a particular field. */
  @GetMapping
  public SnippetPage listSnippets(
      @RequestParam(defaultValue = "") String location,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    if (page < 0 || page > 10_000 || size < 1 || size > 100) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    if (!Set.of("", "documentNotes", "lineDescription", "freeText", "mail").contains(location)) {
      throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
    }
    List<TextSnippetDto> rows = snippets.page(location, page * size, size + 1);
    return new SnippetPage(rows.subList(0, Math.min(rows.size(), size)), rows.size() > size);
  }

  /** Creates a snippet with its placeholders intact. */
  @PostMapping
  public TextSnippetDto createSnippet(@RequestBody TextSnippetDto snippet) {
    validate(snippet);
    return snippets.create(snippet);
  }

  /** Changes the source for future insertions only. */
  @PutMapping("/{id}")
  public TextSnippetDto updateSnippet(@PathVariable int id, @RequestBody TextSnippetDto snippet) {
    validate(snippet);
    if (!snippets.update(id, snippet)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_SNIPPET);
    }
    return snippet.storedAs(id);
  }

  /** Removes the snippet from the catalog. */
  @DeleteMapping("/{id}")
  public void deleteSnippet(@PathVariable int id) {
    if (!snippets.delete(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_SNIPPET);
    }
  }

  private static void validate(TextSnippetDto snippet) {
    if (snippet.name() == null
        || snippet.name().isBlank()
        || snippet.name().strip().length() > 120
        || snippet.text() == null
        || snippet.text().isBlank()
        || !(snippet.documentNotes()
            || snippet.lineDescription()
            || snippet.freeText()
            || snippet.mail())) {
      throw ApiException.badRequest(RequestErrorCode.SNIPPET_INVALID);
    }
    if (!SnippetVariables.valid(snippet.text())) {
      throw ApiException.badRequest(RequestErrorCode.SNIPPET_VARIABLE);
    }
  }
}
