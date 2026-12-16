package de.billery.api.dto;

import java.util.List;

/**
 * One page of unbilled work ({@code GET /api/unbilled}).
 *
 * @param items the rows of the page, newest work first
 * @param page the 0-based page number
 * @param size the requested page size
 * @param total the number of matching rows across all pages
 */
public record UnbilledItemPageDto(List<UnbilledItemDto> items, int page, int size, long total) {}
