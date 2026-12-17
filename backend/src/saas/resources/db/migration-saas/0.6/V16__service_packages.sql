-- Service packages (core V15, #143): tenant data like every tenant table (V2): foreign key to
-- tenant, default from the session, row-level security (not forced, V10). The app role reaches the
-- tables through the default privileges of V2. Purging a tenant removes them before the catalog.
ALTER TABLE service_package ADD CONSTRAINT fk_service_package_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id);
ALTER TABLE service_package ALTER COLUMN tenant_id SET DEFAULT (current_setting('app.tenant_id'))::int;
ALTER TABLE service_package ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON service_package
    USING (tenant_id = (current_setting('app.tenant_id'))::int)
    WITH CHECK (tenant_id = (current_setting('app.tenant_id'))::int);

ALTER TABLE service_package_line ADD CONSTRAINT fk_service_package_line_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id);
ALTER TABLE service_package_line ALTER COLUMN tenant_id SET DEFAULT (current_setting('app.tenant_id'))::int;
ALTER TABLE service_package_line ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON service_package_line
    USING (tenant_id = (current_setting('app.tenant_id'))::int)
    WITH CHECK (tenant_id = (current_setting('app.tenant_id'))::int);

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

    DELETE FROM service_package_line WHERE tenant_id = p_tenant;
    DELETE FROM service_package WHERE tenant_id = p_tenant;
    DELETE FROM text_snippet WHERE tenant_id = p_tenant;
    DELETE FROM recurring_plan WHERE tenant_id = p_tenant;
    DELETE FROM payment WHERE tenant_id = p_tenant;
    DELETE FROM document_history WHERE tenant_id = p_tenant;
    DELETE FROM invoice_item WHERE tenant_id = p_tenant;
    DELETE FROM unbilled_item WHERE tenant_id = p_tenant;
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
