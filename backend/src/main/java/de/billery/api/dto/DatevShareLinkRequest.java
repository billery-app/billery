package de.billery.api.dto;

import java.time.LocalDate;

/**
 * A new share link for the tax adviser (#73).
 *
 * @param validDays how long it works, 1 to 90 days (default 14)
 * @param periodFrom first date it releases, or null for any
 * @param periodTo last date it releases, or null for any
 * @param withPin whether downloading also needs a six-digit PIN, given separately
 */
public record DatevShareLinkRequest(
    Integer validDays, LocalDate periodFrom, LocalDate periodTo, Boolean withPin) {}
