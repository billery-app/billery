package de.billery.api.dto;

/**
 * IDs of records created during the interactive onboarding tour that the user opted to remove from
 * the database at the end of the walkthrough. Every field is optional ({@code null} means keep).
 *
 * @param invoiceId draft invoice created during the tour
 * @param offerId offer created during the tour
 * @param serviceId service created during the tour
 * @param articleId article created during the tour
 * @param customerId customer created during the tour
 * @param ownerId owner created during the tour
 */
public record TourCleanupRequest(
    Integer invoiceId,
    Integer offerId,
    Integer serviceId,
    Integer articleId,
    Integer customerId,
    Integer ownerId) {}
