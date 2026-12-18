package de.billery.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * The body of {@code PUT /api/invoices/{id}}: an {@link InvoiceDto} that also knows which fields
 * the client sent as an explicit {@code null}. A record alone cannot tell them from missing ones.
 *
 * <p>For the optional dates ({@code dueDate}, {@code offerValidUntil}, {@code workStartDate},
 * {@code workEndDate}) {@code null} clears the stored date. Missing fields keep their stored value.
 * {@code invoiceDate} is required, so {@code null} keeps it too. The exception is {@code
 * templateId}: {@code null} or missing means "use the type default".
 *
 * @param document the fields as sent
 * @param nulls the names of the fields sent as {@code null}
 */
@JsonDeserialize(using = DocumentUpdate.Reader.class)
@Schema(implementation = InvoiceDto.class)
public record DocumentUpdate(InvoiceDto document, Set<String> nulls) {

  /**
   * @param stored the stored payment deadline (ISO, empty for none)
   * @return the deadline after the update
   */
  public String dueDate(String stored) {
    return date("dueDate", document.dueDate(), stored);
  }

  /**
   * @param stored the stored validity of an offer (ISO, empty for none)
   * @return the validity after the update
   */
  public String offerValidUntil(String stored) {
    return date("offerValidUntil", document.offerValidUntil(), stored);
  }

  /**
   * @param stored the stored start of the service period (ISO, empty for none)
   * @return the start after the update
   */
  public String workStartDate(String stored) {
    return date("workStartDate", document.workStartDate(), stored);
  }

  /**
   * @param stored the stored end of the service period (ISO, empty for none)
   * @return the end after the update
   */
  public String workEndDate(String stored) {
    return date("workEndDate", document.workEndDate(), stored);
  }

  private String date(String field, LocalDate sent, String stored) {
    if (sent != null) {
      return sent.toString();
    }
    return nulls.contains(field) ? "" : stored;
  }

  /** Reads the document as any other request does and notes its explicit nulls. */
  static final class Reader extends ValueDeserializer<DocumentUpdate> {

    @Override
    public DocumentUpdate deserialize(JsonParser parser, DeserializationContext context) {
      JsonNode body = context.readTree(parser);
      InvoiceDto document = context.readTreeAsValue(body, InvoiceDto.class);
      Set<String> nulls =
          body.properties().stream()
              .filter(field -> field.getValue().isNull())
              .map(Map.Entry::getKey)
              .collect(Collectors.toUnmodifiableSet());
      return new DocumentUpdate(document, nulls);
    }
  }
}
