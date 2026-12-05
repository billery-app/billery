-- ============================================================================
-- V4: the company logo with the company data (#94)
-- ============================================================================
--
-- The address of an uploaded image; the SPA offers to copy it into the header of the default
-- templates. The templates keep their own copy, so changing the company data never changes a
-- template (and issued documents keep their frozen HTML anyway).
ALTER TABLE owner ADD COLUMN logo_url VARCHAR(2048);
