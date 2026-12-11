package de.billery.datev;

import de.billery.api.dto.DatevLinkExportRequest;
import de.billery.api.dto.DatevLinkInfo;
import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.dto.DatevShareLinkCreated;
import de.billery.api.dto.DatevShareLinkDto;
import de.billery.api.dto.DatevShareLinkRequest;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.audit.AuditTrail;
import de.billery.data.Owner;
import de.billery.repository.DatevShareLinkRepository;
import de.billery.repository.DatevShareLinkRepository.StoredLink;
import de.billery.repository.OwnerRepository;
import de.billery.tenant.ShareLinkScope;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Share links for the tax adviser (#73): the company hands out a link instead of an account.
 * Whoever holds it downloads the DATEV export with their own consultant and client number (never
 * stored), until it expires (14 days by default, at most 90) or is revoked, only for its period,
 * and with a PIN if the company chose one. Five wrong PINs lock the link. The token and the PIN are
 * shown once and stored only as hashes ({@link ShareLinkSecrets}); in SaaS the token alone decides
 * the company ({@link ShareLinkScope}).
 */
@Service
public class DatevShareLinkService {

  /** Wrong PINs that lock a link. */
  public static final int MAX_FAILED_PINS = 5;

  /** Validity of a new link unless the company chooses another. */
  public static final int DEFAULT_DAYS = 14;

  /** The longest validity. */
  public static final int MAX_DAYS = 90;

  private final DatevShareLinkRepository links;
  private final ShareLinkScope scope;
  private final DatevExportService exports;
  private final OwnerRepository owners;
  private final AuditTrail auditTrail;
  private final Clock clock;

  /**
   * @param links the stored links
   * @param scope the company of a token
   * @param exports builds the export
   * @param owners names the company on the adviser's page
   * @param auditTrail records links and downloads (SaaS: the administration log)
   */
  @Autowired
  public DatevShareLinkService(
      DatevShareLinkRepository links,
      ShareLinkScope scope,
      DatevExportService exports,
      OwnerRepository owners,
      AuditTrail auditTrail) {
    this(links, scope, exports, owners, auditTrail, Clock.systemDefaultZone());
  }

  DatevShareLinkService(
      DatevShareLinkRepository links,
      ShareLinkScope scope,
      DatevExportService exports,
      OwnerRepository owners,
      AuditTrail auditTrail,
      Clock clock) {
    this.links = links;
    this.scope = scope;
    this.exports = exports;
    this.owners = owners;
    this.auditTrail = auditTrail;
    this.clock = clock;
  }

  /**
   * Creates a link.
   *
   * @param request validity, period, PIN or not
   * @return the link with its token and PIN, shown this once
   * @throws BadRequestException (400) for a validity outside 1 to 90 days or a reversed period
   */
  public DatevShareLinkCreated create(DatevShareLinkRequest request) {
    int days = request.validDays() == null ? DEFAULT_DAYS : request.validDays();
    if (days < 1 || days > MAX_DAYS) {
      throw new BadRequestException(DatevErrorCode.DATEV_LINK_DAYS.with("max", MAX_DAYS));
    }
    if (request.periodFrom() != null
        && request.periodTo() != null
        && request.periodFrom().isAfter(request.periodTo())) {
      throw new BadRequestException(ErrorCode.EXPORT_PERIOD_INVALID.with());
    }
    boolean withPin = Boolean.TRUE.equals(request.withPin());
    String token = ShareLinkSecrets.newToken();
    String pin = withPin ? ShareLinkSecrets.newPin() : null;
    LocalDateTime createdAt = now();
    LocalDateTime expiresAt = createdAt.plusDays(days);
    int id =
        links.insert(
            ShareLinkSecrets.tokenHash(token),
            createdAt,
            expiresAt,
            request.periodFrom(),
            request.periodTo(),
            pin == null ? null : ShareLinkSecrets.pinHash(pin));
    auditTrail.datevLinkCreated(expiresAt, request.periodFrom(), request.periodTo(), withPin);
    return new DatevShareLinkCreated(id, token, pin, expiresAt);
  }

  /**
   * @return the links that are neither revoked nor expired, newest first
   */
  public List<DatevShareLinkDto> list() {
    return links.findCurrent(now()).stream()
        .map(
            l ->
                new DatevShareLinkDto(
                    l.id(),
                    l.createdAt(),
                    l.expiresAt(),
                    l.periodFrom(),
                    l.periodTo(),
                    l.pinHash() != null,
                    l.failedPins() >= MAX_FAILED_PINS,
                    l.useCount(),
                    l.lastUsedAt()))
        .toList();
  }

  /**
   * Revokes a link; it stops working at once.
   *
   * @param id the link
   */
  public void revoke(int id) {
    if (links.revoke(id, now())) {
      auditTrail.datevLinkRevoked(id);
    }
  }

  /**
   * What the adviser's page shows before the export. A link with PIN reveals nothing without it,
   * not even whose it is: the page asks for the PIN first. A wrong PIN counts toward the lock here
   * as in the export, so the PIN cannot be guessed through this call.
   *
   * @param token the link's token
   * @param pin the PIN, or null to learn only whether one is needed
   * @return company, validity, period, PIN or not; for a link with PIN and no PIN only that a PIN
   *     is needed
   * @throws DatevLinkException 404 for an unusable link, 403 for a wrong PIN, 410 for a locked one
   */
  public DatevLinkInfo info(String token, String pin) {
    return inCompanyOf(
        token,
        () -> {
          StoredLink link = usable(token);
          if (link.pinHash() != null && (pin == null || pin.isBlank())) {
            return new DatevLinkInfo(null, null, null, null, true);
          }
          checkPin(link, pin);
          return new DatevLinkInfo(
              companyName(),
              link.expiresAt(),
              link.periodFrom(),
              link.periodTo(),
              link.pinHash() != null);
        });
  }

  /**
   * The adviser's export through a link.
   *
   * @param token the link's token
   * @param request PIN, period and the adviser's settings for this download
   * @return the export
   * @throws DatevLinkException 404 for an unusable link, 403 for a wrong PIN, 410 for a locked one
   * @throws BadRequestException (400) for missing numbers, a period outside the link's, or as
   *     {@link DatevExportService#export(DatevSettingsDto, LocalDate, LocalDate)}
   */
  public DatevExportService.DatevExport export(String token, DatevLinkExportRequest request) {
    return inCompanyOf(
        token,
        () -> {
          StoredLink link = usable(token);
          checkPin(link, request.pin());
          LocalDate from = request.from();
          LocalDate to = request.to();
          if (from == null || to == null || from.isAfter(to)) {
            throw new BadRequestException(ErrorCode.EXPORT_PERIOD_INVALID.with());
          }
          if ((link.periodFrom() != null && from.isBefore(link.periodFrom()))
              || (link.periodTo() != null && to.isAfter(link.periodTo()))) {
            throw new BadRequestException(
                DatevErrorCode.DATEV_LINK_PERIOD.with(
                    "start", germanDate(link.periodFrom()), "end", germanDate(link.periodTo())));
          }
          DatevSettingsDto given = request.settings();
          if (given == null || given.consultantNumber() == null || given.clientNumber() == null) {
            throw new BadRequestException(DatevErrorCode.DATEV_LINK_NUMBERS.with());
          }
          DatevExportService.DatevExport export =
              exports.export(DatevSettingsService.check(given), from, to);
          links.countUse(link.id(), now());
          auditTrail.datevExported(from, to, export.documentCount(), true);
          return export;
        });
  }

  private <T> T inCompanyOf(String token, Supplier<T> work) {
    if (token == null || token.isBlank()) {
      throw invalid();
    }
    T result = scope.inCompanyOf(ShareLinkSecrets.tokenHash(token.strip()), work);
    if (result == null) {
      throw invalid();
    }
    return result;
  }

  /** The link of a token if it can still be used; locked links are refused with 410. */
  private StoredLink usable(String token) {
    StoredLink link = links.findByTokenHash(ShareLinkSecrets.tokenHash(token.strip()));
    if (link == null || link.revokedAt() != null || !link.expiresAt().isAfter(now())) {
      throw invalid();
    }
    if (link.failedPins() >= MAX_FAILED_PINS) {
      throw new DatevLinkException(HttpStatus.GONE, DatevErrorCode.DATEV_LINK_LOCKED.with());
    }
    return link;
  }

  /**
   * Checks a PIN. The attempt is reserved first, in one conditional update: parallel requests can
   * never check more than {@link #MAX_FAILED_PINS} PINs, and none is checked once the link is
   * locked. A right PIN gives its attempt back; a wrong one keeps it (committed at once).
   */
  private void checkPin(StoredLink link, String pin) {
    if (link.pinHash() == null) {
      return;
    }
    if (!links.reservePinAttempt(link.id(), MAX_FAILED_PINS)) {
      throw new DatevLinkException(HttpStatus.GONE, DatevErrorCode.DATEV_LINK_LOCKED.with());
    }
    if (ShareLinkSecrets.pinMatches(pin, link.pinHash())) {
      links.releasePinAttempt(link.id());
      return;
    }
    int failed = links.failedPins(link.id());
    if (failed >= MAX_FAILED_PINS) {
      auditTrail.datevLinkLocked(link.id());
      throw new DatevLinkException(HttpStatus.GONE, DatevErrorCode.DATEV_LINK_LOCKED.with());
    }
    throw new DatevLinkException(
        HttpStatus.FORBIDDEN, DatevErrorCode.DATEV_LINK_PIN.with("left", MAX_FAILED_PINS - failed));
  }

  private String companyName() {
    List<Owner> all = owners.findAll();
    if (all.isEmpty()) {
      return "";
    }
    Owner owner = all.get(0);
    String company = owner.getCompanyName();
    return company != null && !company.isBlank()
        ? company
        : ((owner.getFirstName() == null ? "" : owner.getFirstName())
                + " "
                + (owner.getLastName() == null ? "" : owner.getLastName()))
            .strip();
  }

  private static String germanDate(LocalDate date) {
    return date == null
        ? "…"
        : date.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
  }

  private static DatevLinkException invalid() {
    return new DatevLinkException(HttpStatus.NOT_FOUND, DatevErrorCode.DATEV_LINK_INVALID.with());
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock);
  }
}
