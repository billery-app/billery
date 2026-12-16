package de.billery.api.dto;

import java.util.List;

/**
 * One page of a customer's earlier lines ({@code GET /api/customers/{id}/items}).
 *
 * @param items the lines of the page, newest document first
 * @param page the 0-based page number
 * @param size the requested page size
 * @param total the number of matching lines across all pages
 */
public record CustomerItemPageDto(List<CustomerItemDto> items, int page, int size, long total) {}
