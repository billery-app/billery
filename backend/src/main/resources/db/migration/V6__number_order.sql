-- ============================================================================
-- V6: the order of document numbers (#82, step 2)
-- ============================================================================
--
-- Document numbers may now have any structure (R26-15, 2026-0815, RG10042), and their text no
-- longer sorts in the order they were given (R9 after R10). So every number records where it
-- stands when it is given: the year of the document's date and the counter. The document list
-- sorts by them; a version of an offer (AN-2026-005/2) sorts with its group's first document.
--
-- Existing numbers all have the old structure PREFIX-YEAR-COUNTER and are read once here. A number
-- of another form (typed in by hand before numbers were given by the system) keeps NULL and sorts
-- after the numbered documents.
-- ============================================================================

ALTER TABLE invoice ADD COLUMN number_year INT;
ALTER TABLE invoice ADD COLUMN number_sequence INT;

UPDATE invoice
SET number_year = CAST(substring(document_number FROM '^.+-([0-9]{4})-[0-9]{1,9}$') AS INT),
    number_sequence = CAST(substring(document_number FROM '^.+-[0-9]{4}-([0-9]{1,9})$') AS INT)
WHERE document_number ~ '^.+-[0-9]{4}-[0-9]{1,9}$';
