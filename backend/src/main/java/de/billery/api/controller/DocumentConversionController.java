package de.billery.api.controller;

import de.billery.api.dto.InvoiceDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.document.DocumentRevision;
import de.billery.document.OfferConversion;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /api/invoices/{id}/convert}: an accepted offer into an invoice draft, a cost
 * calculation into an offer, in one step ({@link OfferConversion}). Repeating the request returns
 * the same draft. {@code POST /api/invoices/{id}/revise}: the next version of an edited offer or
 * cost calculation ({@link DocumentRevision}).
 */
@RestController
public class DocumentConversionController {

  private final OfferConversion conversion;
  private final DocumentRevision revision;
  private final InvoiceDtoMapper dtos;

  /**
   * @param conversion converts the document
   * @param revision makes the next version of an edited offer or cost calculation
   * @param dtos turns the draft into the answer
   */
  public DocumentConversionController(
      OfferConversion conversion, DocumentRevision revision, InvoiceDtoMapper dtos) {
    this.conversion = conversion;
    this.revision = revision;
    this.dtos = dtos;
  }

  /**
   * Body of {@code POST /api/invoices/{id}/convert}.
   *
   * @param invoiceDate the new document's date
   * @param dueDate its due date, or null for none
   */
  public record ConvertRequest(LocalDate invoiceDate, LocalDate dueDate) {}

  /**
   * Converts a document.
   *
   * @param id the offer or cost calculation
   * @param request the dates of the new document
   * @return the new draft (also on a repeated request); 400 without date, 404 for an unknown
   *     document, 409 for a document that cannot be converted
   */
  @PostMapping("/api/invoices/{id}/convert")
  public InvoiceDto convert(@PathVariable int id, @RequestBody ConvertRequest request) {
    if (request == null || request.invoiceDate() == null) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    return dtos.one(conversion.convert(id, request.invoiceDate(), request.dueDate()));
  }

  /**
   * The edited content of a sent, accepted or rejected offer or cost calculation becomes its next
   * version, and the edited one is cancelled, in one step ({@link DocumentRevision}).
   *
   * @param id the edited document
   * @param edited its content as the editor has it
   * @return the new version; 404 for an unknown document, 409 when it cannot get a new version
   */
  @PostMapping("/api/invoices/{id}/revise")
  public InvoiceDto revise(@PathVariable int id, @RequestBody InvoiceDto edited) {
    if (edited == null) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    return dtos.one(revision.revise(id, edited));
  }
}
