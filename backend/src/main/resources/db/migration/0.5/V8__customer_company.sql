-- ============================================================================
-- V8: customers are a person or a company (#119)
-- ============================================================================
--
-- A person needs first and last name; a company needs its name, and first and last name are its
-- optional contact person. Existing customers stay persons with their data unchanged.
ALTER TABLE customer ADD COLUMN customer_type VARCHAR(10) NOT NULL DEFAULT 'PERSON';
ALTER TABLE customer ADD COLUMN company_name VARCHAR(255);
ALTER TABLE customer ALTER COLUMN first_name DROP NOT NULL;
ALTER TABLE customer ALTER COLUMN last_name DROP NOT NULL;
ALTER TABLE customer ADD CONSTRAINT chk_customer_type CHECK (
    (customer_type = 'PERSON' AND first_name IS NOT NULL AND last_name IS NOT NULL)
    OR (customer_type = 'COMPANY' AND company_name IS NOT NULL));
