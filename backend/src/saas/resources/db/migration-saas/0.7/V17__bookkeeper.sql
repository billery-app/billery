-- Preserve document work for existing members and outstanding invitations.
ALTER TABLE tenant_member DROP CONSTRAINT tenant_member_role_check,
    ADD CONSTRAINT tenant_member_role_check CHECK (role IN ('OWNER', 'ADMIN', 'BOOKKEEPER', 'ACCOUNTANT', 'READER'));
ALTER TABLE tenant_invitation DROP CONSTRAINT tenant_invitation_role_check,
    ADD CONSTRAINT tenant_invitation_role_check CHECK (role IN ('OWNER', 'ADMIN', 'BOOKKEEPER', 'ACCOUNTANT', 'READER'));

UPDATE tenant_member SET role = 'BOOKKEEPER' WHERE role = 'ACCOUNTANT';
UPDATE tenant_invitation SET role = 'BOOKKEEPER' WHERE role = 'ACCOUNTANT' AND accepted_at IS NULL AND expires_at > CURRENT_TIMESTAMP;
