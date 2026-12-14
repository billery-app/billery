-- Immutable settlement details for invoices linked to an offer by parent_invoice_id.
-- Existing documents have no series. No new foreign keys or tenant-owned tables.
ALTER TABLE invoice ADD COLUMN billing_snapshot TEXT;
