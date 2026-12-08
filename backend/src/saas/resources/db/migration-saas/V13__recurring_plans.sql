-- Recurring invoices (#71): the plans of core V5 become tenant data, and the background job learns
-- which companies have due plans without reading other companies' rows.

-- recurring_plan: like every tenant table (V2): foreign key to tenant, default from the session,
-- row-level security (not forced, V10).
ALTER TABLE recurring_plan ADD CONSTRAINT fk_recurring_plan_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id);
ALTER TABLE recurring_plan ALTER COLUMN tenant_id SET DEFAULT (current_setting('app.tenant_id'))::int;
ALTER TABLE recurring_plan ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON recurring_plan
    USING (tenant_id = (current_setting('app.tenant_id'))::int)
    WITH CHECK (tenant_id = (current_setting('app.tenant_id'))::int);

-- The companies with a plan due on p_today: only their ids, only active companies (a suspended or
-- closed company is read-only). The job (SaasRecurringInvoiceJob) then works in each company's own
-- context, under row-level security like a request. Runs as the owner of the table, which row-level
-- security does not bind.
CREATE FUNCTION recurring_due_tenants(p_today DATE) RETURNS SETOF INT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    SELECT DISTINCT p.tenant_id
    FROM recurring_plan p
    JOIN tenant t ON t.id = p.tenant_id
    WHERE p.active = 1 AND p.next_date <= p_today
      AND (p.end_date IS NULL OR p.next_date <= p.end_date)
      AND t.status = 'ACTIVE'
    ORDER BY p.tenant_id
$$;
REVOKE ALL ON FUNCTION recurring_due_tenants(DATE) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION recurring_due_tenants(DATE) TO billery_app;

-- Purging a tenant removes its plans as well (operator function of V9, otherwise unchanged).
CREATE OR REPLACE FUNCTION purge_tenant(p_tenant INT) RETURNS VOID
LANGUAGE plpgsql
AS $$
BEGIN
    IF p_tenant = 1 THEN
        RAISE EXCEPTION 'Tenant 1 holds the seed data and is not purged';
    END IF;
    PERFORM set_config('app.tenant_id', p_tenant::text, true);

    UPDATE payment SET reverses_payment_id = NULL WHERE tenant_id = p_tenant;
    UPDATE invoice_period SET previous_period_id = NULL WHERE tenant_id = p_tenant;
    UPDATE invoice SET period_id = NULL, cancels_invoice_id = NULL, parent_invoice_id = NULL,
                       converted_to_invoice_id = NULL WHERE tenant_id = p_tenant;

    DELETE FROM recurring_plan WHERE tenant_id = p_tenant;
    DELETE FROM payment WHERE tenant_id = p_tenant;
    DELETE FROM document_history WHERE tenant_id = p_tenant;
    DELETE FROM invoice_item WHERE tenant_id = p_tenant;
    DELETE FROM invoice_period WHERE tenant_id = p_tenant;
    DELETE FROM invoice WHERE tenant_id = p_tenant;
    DELETE FROM service WHERE tenant_id = p_tenant;
    DELETE FROM article WHERE tenant_id = p_tenant;
    DELETE FROM equipment WHERE tenant_id = p_tenant;
    DELETE FROM customer WHERE tenant_id = p_tenant;
    DELETE FROM invoice_template WHERE tenant_id = p_tenant;
    DELETE FROM document_number_series WHERE tenant_id = p_tenant;
    DELETE FROM user_settings WHERE tenant_id = p_tenant;
    DELETE FROM mail_account WHERE tenant_id = p_tenant;
    DELETE FROM owner WHERE tenant_id = p_tenant;
    DELETE FROM tenant_invitation WHERE tenant_id = p_tenant;
    DELETE FROM tenant_member WHERE tenant_id = p_tenant;
    DELETE FROM tenant_audit WHERE tenant_id = p_tenant;
    DELETE FROM sign_in_log WHERE tenant_id = p_tenant;
    DELETE FROM tenant WHERE id = p_tenant;
END
$$;
