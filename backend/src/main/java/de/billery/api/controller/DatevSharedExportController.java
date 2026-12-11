package de.billery.api.controller;

import de.billery.api.dto.DatevLinkExportRequest;
import de.billery.api.dto.DatevLinkInfo;
import de.billery.api.error.ErrorBody;
import de.billery.datev.DatevExportService;
import de.billery.datev.DatevLinkException;
import de.billery.datev.DatevShareLinkService;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The tax adviser's side of a share link (#73), without sign-in: the token alone authorises, and
 * only for the DATEV export of its company and period. The token travels in the {@value #HEADER}
 * header, never in the address (the page keeps it in the URL fragment), so it ends up in neither
 * access logs nor referrers. Answers are not cached and send no referrer.
 */
@RestController
public class DatevSharedExportController {

  /** The header with the link's token. */
  public static final String HEADER = "X-Datev-Link";

  /** The header with the link's PIN, if it has one. */
  public static final String PIN_HEADER = "X-Datev-Link-Pin";

  private final DatevShareLinkService links;

  /**
   * @param links the links
   */
  public DatevSharedExportController(DatevShareLinkService links) {
    this.links = links;
  }

  /**
   * @param token the link's token
   * @param pin the PIN of a link that has one; without it such a link reveals only that it needs
   *     one
   * @return company, validity, period, PIN or not; 404 for an unusable link, 403 for a wrong PIN,
   *     410 for a locked one
   */
  @GetMapping("/api/datev-link")
  public ResponseEntity<DatevLinkInfo> info(
      @RequestHeader(HEADER) String token,
      @RequestHeader(value = PIN_HEADER, required = false) String pin) {
    return noStore().body(links.info(token, pin));
  }

  /**
   * The export: a ZIP with Buchungsstapel and customer master data.
   *
   * @param token the link's token
   * @param request PIN, period and the adviser's own settings (not stored)
   * @return the ZIP; 403 for a wrong PIN, 404 / 410 as {@link #info}, 400 for missing numbers or a
   *     period outside the link's
   */
  @PostMapping("/api/datev-link/export")
  public ResponseEntity<byte[]> export(
      @RequestHeader(HEADER) String token, @RequestBody DatevLinkExportRequest request) {
    DatevExportService.DatevExport export = links.export(token, request);
    return noStore()
        .contentType(MediaType.parseMediaType("application/zip"))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(export.filename()).build().toString())
        .body(export.content());
  }

  /**
   * A refused link request, with its status and message.
   *
   * @param e the refusal
   * @return the answer
   */
  @ExceptionHandler(DatevLinkException.class)
  public ResponseEntity<Map<String, Object>> refused(DatevLinkException e) {
    return ResponseEntity.status(e.status())
        .cacheControl(CacheControl.noStore())
        .header("Referrer-Policy", "no-referrer")
        .body(ErrorBody.from(e.userMessage()));
  }

  private static ResponseEntity.BodyBuilder noStore() {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header("Referrer-Policy", "no-referrer");
  }
}
