package de.billery.api.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * What the tax adviser's page shows about a share link before the export (#73). For a link with PIN
 * asked without it, everything but {@code pinRequired} is null.
 *
 * @param companyName whose data the link releases
 * @param expiresAt when it stops working
 * @param periodFrom first date it releases, or null for any
 * @param periodTo last date it releases, or null for any
 * @param pinRequired whether a PIN is needed
 */
public record DatevLinkInfo(
    String companyName,
    LocalDateTime expiresAt,
    LocalDate periodFrom,
    LocalDate periodTo,
    boolean pinRequired) {}
