-- ============================================================================
-- V11: an offer's validity in offer_valid_until (Prüfbericht F5)
-- ============================================================================
--
-- The editor wrote an offer's "Gültig bis" into due_date, while the "Abgelaufen"
-- filter compared offer_valid_until, which no write path set: the filter never
-- found an offer. Since 0.5 an offer's validity is offer_valid_until
-- (DocumentDeadline); this copies the dates stored so far. due_date of an offer
-- is left as it is (no longer read), so no stored value of an issued offer
-- changes; its PDF comes from its snapshot anyway.
UPDATE invoice SET offer_valid_until = due_date
WHERE document_type_id = 2 AND offer_valid_until IS NULL AND due_date IS NOT NULL;
