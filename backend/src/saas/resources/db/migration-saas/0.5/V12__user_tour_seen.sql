-- Whether the user finished or skipped the introductory tour (#14): per person, so it does not start
-- again in every new browser or on every device (before, the SaaS kept it in localStorage).
ALTER TABLE app_user ADD COLUMN tour_seen BOOLEAN NOT NULL DEFAULT FALSE;
