-- New versions of the terms or the AV-Vertrag (#36): the owners of every active company are told by
-- mail (saas.provisioning.LegalNoticeMailer). Row-level security shows the application only the
-- active tenant, so this function (run with the owner's rights) answers the one question the mail
-- needs across tenants: which owners of which active companies have neither accepted nor been told
-- about the given versions. It returns nothing else (no other columns, no other tenants' data) and
-- only the application may call it. Accepting and "told" are rows of tenant_audit
-- (LEGAL_ACCEPTED, LEGAL_NOTIFIED) whose details are the versions, e.g. 'terms=2027-01;dpa=1.1'.
CREATE FUNCTION legal_notice_recipients(p_versions VARCHAR)
RETURNS TABLE (tenant_id INT, tenant_name VARCHAR, email VARCHAR)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    SELECT t.id, t.name, u.email
    FROM tenant t
    JOIN tenant_member m ON m.tenant_id = t.id AND m.role = 'OWNER'
    JOIN app_user u ON u.id = m.user_id
    WHERE t.status = 'ACTIVE'
      AND u.email <> ''
      AND NOT EXISTS (
          SELECT 1 FROM tenant_audit a
          WHERE a.tenant_id = t.id
            AND a.action IN ('LEGAL_ACCEPTED', 'LEGAL_NOTIFIED')
            AND a.details = p_versions)
    ORDER BY t.id, u.email
$$;

REVOKE ALL ON FUNCTION legal_notice_recipients(VARCHAR) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION legal_notice_recipients(VARCHAR) TO billery_app;
