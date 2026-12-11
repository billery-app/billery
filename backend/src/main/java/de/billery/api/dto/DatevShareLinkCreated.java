package de.billery.api.dto;

import java.time.LocalDateTime;

/**
 * A share link just created (#73): the token and the PIN are shown this once and never stored.
 *
 * @param id the link
 * @param token the secret part of the link ({@code /datev-link#<token>})
 * @param pin the six-digit PIN, or null for a link without PIN
 * @param expiresAt when it stops working
 */
public record DatevShareLinkCreated(int id, String token, String pin, LocalDateTime expiresAt) {}
