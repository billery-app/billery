package de.billery.api.controller;

import de.billery.api.dto.DunningDto;
import de.billery.api.dto.DunningRequest;
import de.billery.document.DunningService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The payment reminders and dunning letters of an invoice ({@code /api/invoices/{id}/dunnings},
 * #70): list and create. A dunning is created issued and frozen; its PDF, mail and history are
 * served by the document endpoints under its own id. Nothing here sends a mail.
 */
@RestController
@RequestMapping("/api/invoices/{id}/dunnings")
public class DunningController {

  private final DunningService dunnings;

  /**
   * Creates the controller.
   *
   * @param dunnings lists and creates the dunnings
   */
  public DunningController(DunningService dunnings) {
    this.dunnings = dunnings;
  }

  /**
   * Lists the dunnings of an invoice.
   *
   * @param id the invoice
   * @return its dunnings, lowest stage first; 404 if the invoice does not exist
   */
  @GetMapping
  public List<DunningDto> list(@PathVariable Integer id) {
    return dunnings.list(id).stream().map(DunningDto::from).toList();
  }

  /**
   * Creates a payment reminder or dunning letter for an overdue invoice.
   *
   * @param id the overdue invoice
   * @param body stage, fee, new deadline and letter text
   * @return the new dunning; 400 for invalid input, 409 if the invoice is not overdue or already
   *     has this stage
   */
  @PostMapping
  public DunningDto create(@PathVariable Integer id, @RequestBody DunningRequest body) {
    return DunningDto.from(dunnings.create(id, body));
  }
}
