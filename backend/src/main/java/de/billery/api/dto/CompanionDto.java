package de.billery.api.dto;

/**
 * A catalog item that usually comes along with another one on the invoices ("Du berechnest bei
 * dieser Leistung normalerweise auch eine Anfahrt"): {@code together} of the {@code total} invoices
 * with {@code forKey} also have it.
 *
 * @param forKey the item it comes along with, as {@code type:id}
 * @param itemType {@code service} or {@code article}
 * @param itemId the companion's catalog id
 * @param together the invoices with both
 * @param total the invoices with {@code forKey}
 */
public record CompanionDto(String forKey, String itemType, int itemId, long together, long total) {}
