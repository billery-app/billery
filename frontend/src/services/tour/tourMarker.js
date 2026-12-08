/**
 * Whether the interactive first steps (#78) are running. While they are, `baseService` marks every
 * `POST` with the header `X-Billery-Tour: 1`; the backend notes the records those requests create
 * (`tour/TourRecords`) and `POST /api/tour/cleanup` deletes only those, never another record whose
 * id it is sent. Set by `utils/tour/guidedTour.ts`; kept in its own module so the API client does not
 * import the walkthrough.
 */
export const tourMarker = { active: false }

/** Header name, the same as `TourRecords.HEADER` in the backend. */
export const TOUR_HEADER = 'X-Billery-Tour'
