-- ============================================================================
-- V10: quantities with four decimals (Prüfbericht F4)
-- ============================================================================
--
-- The quantity was DECIMAL(10,2): a quantity of 0.125 was stored as 0.13 while
-- its line total had been computed from 0.125. The quantity is now kept as
-- entered, up to four decimals (DocumentService refuses more); the integer
-- part stays at eight digits. Widening the scale keeps every stored value.
ALTER TABLE invoice_item ALTER COLUMN quantity TYPE DECIMAL(12,4);
