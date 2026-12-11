-- Share links for the tax adviser's DATEV export (#73): the links of core V9 become tenant data, and
-- the unauthenticated link endpoint learns which company a token belongs to without reading other
-- companies' rows.

-- datev_share_link: like every tenant table (V2): foreign key to tenant, default from the session,
-- row-level security (not forced, V10).
ALTER TABLE datev_share_link ADD CONSTRAINT fk_datev_share_link_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id);
ALTER TABLE datev_share_link ALTER COLUMN tenant_id SET DEFAULT (current_setting('app.tenant_id'))::int;
ALTER TABLE datev_share_link ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON datev_share_link
    USING (tenant_id = (current_setting('app.tenant_id'))::int)
    WITH CHECK (tenant_id = (current_setting('app.tenant_id'))::int);

-- The company of a link: only its id, only for a link that is neither revoked nor expired, and only
-- for an active or suspended company (a suspended one may still export; a closed one may not). A
-- link locked by wrong PINs is returned, so the service can say it is locked. The request then works
-- in that company's own context, under row-level security (SaasShareLinkScope). Runs as the owner
-- of the table, which row-level security does not bind.
CREATE FUNCTION datev_link_tenant(p_token_hash VARCHAR) RETURNS INT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    SELECT l.tenant_id
    FROM datev_share_link l
    JOIN tenant t ON t.id = l.tenant_id
    WHERE l.token_hash = p_token_hash
      AND l.revoked_at IS NULL
      AND l.expires_at > CURRENT_TIMESTAMP
      AND t.status IN ('ACTIVE', 'SUSPENDED')
$$;
REVOKE ALL ON FUNCTION datev_link_tenant(VARCHAR) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION datev_link_tenant(VARCHAR) TO billery_app;

-- Purging a tenant removes its links as well (operator function of V13, otherwise unchanged).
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

    DELETE FROM datev_share_link WHERE tenant_id = p_tenant;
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
