package de.billery.api.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A share link as the company sees it (#73), without its secrets.
 *
 * @param id the link
 * @param createdAt when it was created
 * @param expiresAt when it stops working
 * @param periodFrom first date it releases, or null for any
 * @param periodTo last date it releases, or null for any
 * @param pinRequired whether it needs a PIN
 * @param locked whether too many wrong PINs locked it
 * @param useCount how often the export was downloaded with it
 * @param lastUsedAt the last download, or null
 */
public record DatevShareLinkDto(
    int id,
    LocalDateTime createdAt,
    LocalDateTime expiresAt,
    LocalDate periodFrom,
    LocalDate periodTo,
    boolean pinRequired,
    boolean locked,
    int useCount,
    LocalDateTime lastUsedAt) {}
