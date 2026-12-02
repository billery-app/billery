package de.billery.api.dto;

/**
 * Reports which records from a {@link TourCleanupRequest} were actually deleted from the database.
 *
 * @param invoice whether the draft invoice was deleted
 * @param offer whether the offer was deleted
 * @param service whether the service was deleted
 * @param article whether the article was deleted
 * @param customer whether the customer was deleted (skipped if other documents still reference it)
 * @param owner whether the owner was deleted
 */
public record TourCleanupResult(
    boolean invoice,
    boolean offer,
    boolean service,
    boolean article,
    boolean customer,
    boolean owner) {}
