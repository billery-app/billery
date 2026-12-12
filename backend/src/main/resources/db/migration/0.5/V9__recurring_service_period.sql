-- ============================================================================
-- V9: optional service period on recurring plans
-- ============================================================================
--
-- Recurring single-day services (e.g. monthly lawn mowing) do not cover a
-- multi-day billing period. When include_service_period = 0, generated drafts
-- leave work_start_date / work_end_date empty instead of filling the interval.
ALTER TABLE recurring_plan
    ADD COLUMN include_service_period SMALLINT NOT NULL DEFAULT 1
    CHECK (include_service_period IN (0, 1));
