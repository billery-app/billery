package de.billery.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * The share links of the DATEV export (#73), table {@code datev_share_link}. Only hashes of token
 * and PIN are stored. The counters change with single conditional statements, so requests at once
 * can neither lose a use nor check more PINs than the lock allows.
 */
@Repository
public class DatevShareLinkRepository extends BaseRepository {

  private static final RowMapper<StoredLink> MAPPER =
      (rs, n) ->
          new StoredLink(
              rs.getInt("id"),
              rs.getString("token_hash"),
              rs.getObject("created_at", LocalDateTime.class),
              rs.getObject("expires_at", LocalDateTime.class),
              rs.getObject("period_from", LocalDate.class),
              rs.getObject("period_to", LocalDate.class),
              rs.getString("pin_hash"),
              rs.getInt("failed_pins"),
              rs.getObject("revoked_at", LocalDateTime.class),
              rs.getObject("last_used_at", LocalDateTime.class),
              rs.getInt("use_count"));

  private final JdbcClient jdbc;

  /**
   * One stored link.
   *
   * @param id the link
   * @param tokenHash SHA-256 of the token
   * @param createdAt when it was created
   * @param expiresAt when it stops working
   * @param periodFrom first date it releases, or null for any
   * @param periodTo last date it releases, or null for any
   * @param pinHash the stored PIN, or null without PIN
   * @param failedPins wrong PINs so far
   * @param revokedAt when it was revoked, or null
   * @param lastUsedAt the last download, or null
   * @param useCount how many downloads
   */
  public record StoredLink(
      int id,
      String tokenHash,
      LocalDateTime createdAt,
      LocalDateTime expiresAt,
      LocalDate periodFrom,
      LocalDate periodTo,
      String pinHash,
      int failedPins,
      LocalDateTime revokedAt,
      LocalDateTime lastUsedAt,
      int useCount) {}

  /**
   * @param jdbc the shared JdbcClient
   */
  public DatevShareLinkRepository(JdbcClient jdbc) {
    super();
    this.jdbc = jdbc;
  }

  /**
   * Stores a new link.
   *
   * @return its id
   */
  public int insert(
      String tokenHash,
      LocalDateTime createdAt,
      LocalDateTime expiresAt,
      LocalDate periodFrom,
      LocalDate periodTo,
      String pinHash) {
    return run(
        "insert datev_share_link",
        () -> {
          KeyHolder keys = new GeneratedKeyHolder();
          jdbc.sql(
                  "INSERT INTO datev_share_link (token_hash, created_at, expires_at, period_from,"
                      + " period_to, pin_hash) VALUES (:hash, :created, :expires, :from, :to, :pin)")
              .param("hash", tokenHash)
              .param("created", createdAt)
              .param("expires", expiresAt)
              .param("from", periodFrom)
              .param("to", periodTo)
              .param("pin", pinHash)
              .update(keys);
          return generatedId(keys);
        });
  }

  /**
   * The links that still exist for the company: not revoked and not expired, newest first (a locked
   * one is listed, so it can be revoked and replaced).
   *
   * @param now the current time
   * @return the links
   */
  public List<StoredLink> findCurrent(LocalDateTime now) {
    return run(
        "findCurrent datev_share_link",
        () ->
            jdbc.sql(
                    "SELECT * FROM datev_share_link WHERE revoked_at IS NULL AND expires_at > :now"
                        + " ORDER BY created_at DESC, id DESC")
                .param("now", now)
                .query(MAPPER)
                .list());
  }

  /**
   * @param tokenHash SHA-256 of the token
   * @return the link, whatever its state, or null if there is none
   */
  public StoredLink findByTokenHash(String tokenHash) {
    return run(
        "findByTokenHash datev_share_link",
        () ->
            jdbc.sql("SELECT * FROM datev_share_link WHERE token_hash = :hash")
                .param("hash", tokenHash)
                .query(MAPPER)
                .optional()
                .orElse(null));
  }

  /**
   * Revokes a link.
   *
   * @return whether a link that was not yet revoked was revoked
   */
  public boolean revoke(int id, LocalDateTime now) {
    return run(
        "revoke datev_share_link",
        () ->
            jdbc.sql(
                        "UPDATE datev_share_link SET revoked_at = :now"
                            + " WHERE id = :id AND revoked_at IS NULL")
                    .param("now", now)
                    .param("id", id)
                    .update()
                > 0);
  }

  /**
   * Reserves one PIN attempt before the PIN is checked: one conditional update, so parallel
   * requests can never check more PINs than {@code max} allows (each holds its reservation until it
   * knows the PIN was right).
   *
   * @param id the link
   * @param max the attempts that lock the link
   * @return whether an attempt was left; false means the link is locked
   */
  public boolean reservePinAttempt(int id, int max) {
    return run(
        "reservePinAttempt datev_share_link",
        () ->
            jdbc.sql(
                        "UPDATE datev_share_link SET failed_pins = failed_pins + 1"
                            + " WHERE id = :id AND failed_pins < :max")
                    .param("id", id)
                    .param("max", max)
                    .update()
                > 0);
  }

  /**
   * Gives back the attempt of a right PIN.
   *
   * @param id the link
   */
  public void releasePinAttempt(int id) {
    run(
        "releasePinAttempt datev_share_link",
        () ->
            jdbc.sql(
                    "UPDATE datev_share_link SET failed_pins = failed_pins - 1"
                        + " WHERE id = :id AND failed_pins > 0")
                .param("id", id)
                .update());
  }

  /**
   * @param id the link
   * @return the wrong PINs so far
   */
  public int failedPins(int id) {
    return run(
        "failedPins datev_share_link",
        () ->
            jdbc.sql("SELECT failed_pins FROM datev_share_link WHERE id = :id")
                .param("id", id)
                .query(Integer.class)
                .single());
  }

  /** Counts a download, atomically. */
  public void countUse(int id, LocalDateTime now) {
    run(
        "countUse datev_share_link",
        () ->
            jdbc.sql(
                    "UPDATE datev_share_link SET use_count = use_count + 1, last_used_at = :now"
                        + " WHERE id = :id")
                .param("now", now)
                .param("id", id)
                .update());
  }
}
