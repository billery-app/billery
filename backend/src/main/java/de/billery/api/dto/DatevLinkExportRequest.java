package de.billery.api.dto;

import java.time.LocalDate;

/**
 * The tax adviser's export through a share link (#73). The settings are the adviser's own entries
 * for this one download and are never stored.
 *
 * @param pin the PIN, if the link needs one
 * @param from first document and payment date
 * @param to last document and payment date
 * @param settings consultant and client number, fiscal year, account length, chart and accounts
 */
public record DatevLinkExportRequest(
    String pin, LocalDate from, LocalDate to, DatevSettingsDto settings) {}
