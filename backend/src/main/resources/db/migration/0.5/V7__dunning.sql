-- ============================================================================
-- V7: payment reminders and dunning letters (#70)
-- ============================================================================
--
-- A dunning (Zahlungserinnerung, 1. Mahnung, 2. Mahnung) is an invoice row of type 7 that refers
-- to the overdue invoice it reminds of. It has no number of its own (identified by stage, the
-- invoice number and its date), is created SENT and frozen (rendered_html), and is no bookkeeping
-- record: no payments, no statistics, no e-invoice. The fee is printed on the dunning only and
-- never changes the invoice's open amount; the open amount is stored as it was at creation so the
-- frozen letter can be reproduced whatever is paid later.
INSERT INTO document_type (id, name) VALUES (7, 'DUNNING') ON CONFLICT DO NOTHING;

ALTER TABLE invoice ADD COLUMN dunned_invoice_id INT NULL;
ALTER TABLE invoice ADD COLUMN dunning_stage SMALLINT NULL;
ALTER TABLE invoice ADD COLUMN dunning_fee DECIMAL(10,2) NULL;
ALTER TABLE invoice ADD COLUMN dunning_open_amount DECIMAL(10,2) NULL;

ALTER TABLE invoice ADD CONSTRAINT invoice_dunned_invoice_id_fkey
    FOREIGN KEY (tenant_id, dunned_invoice_id) REFERENCES invoice(tenant_id, id);
-- One-directional on purpose: nulling the reference (tenant purge) never violates it.
ALTER TABLE invoice ADD CONSTRAINT chk_invoice_dunning CHECK (dunned_invoice_id IS NULL OR
    (dunning_stage BETWEEN 0 AND 2 AND dunning_fee >= 0 AND dunning_open_amount IS NOT NULL));
-- One dunning per stage and invoice, also under a race (the service locks the invoice row too).
CREATE UNIQUE INDEX uq_invoice_dunning_stage ON invoice(tenant_id, dunned_invoice_id, dunning_stage);

-- The default dunning template for every tenant that has templates (tenant_id set explicitly:
-- on SaaS the column default reads app.tenant_id, which is unset during a migration).
INSERT INTO invoice_template (tenant_id, name, document_type_id, html_content, is_default, blocks)
SELECT t.tenant_id, 'Standardmahnung', 7, '<!-- Dunning template -->', 1,
'[{"id":"seed-hdr","type":"header","order":0,"data":{"companyName":"{{firma}}","companySlogan":"","logoUrl":""},"config":{"layout":"logo-left","showSlogan":true}},{"id":"seed-addr-s","type":"address","order":1,"data":{"role":"sender","name":"{{firma}}","address":"{{adresse}}","email":"{{email}}","phone":"{{telefon}}","vatId":"{{ust_id}}"},"config":{"showLabels":true,"label":"Absender"}},{"id":"seed-addr-r","type":"address","order":2,"data":{"role":"receiver","name":"{{kunde}}","address":"{{kunde_strasse}}, {{kunde_plz_ort}}","email":"{{kunde_email}}","phone":"{{kunde_telefon}}","vatId":""},"config":{"showLabels":true,"label":"Empfänger"}},{"id":"seed-meta","type":"invoice-meta","order":3,"data":{"invoiceTitle":"{{mahnstufe}}","invoiceId":"{{rechnungsnummer}}","invoiceDate":"{{rechnungsdatum}}","dueDate":"{{faelligkeitsdatum}}","orderNumber":""},"config":{"showOrderNumber":false,"alignment":"right"}},{"id":"seed-letter","type":"notes","order":4,"data":{"content":"{{notizen}}"},"config":{"showTitle":false,"showBox":false}},{"id":"seed-amount","type":"notes","order":5,"data":{"content":"Offener Rechnungsbetrag: {{offener_betrag}}\nBisherige Mahngebühren: {{bisherige_mahngebuehren}}\nMahngebühr: {{mahngebuehr}}\nZu zahlen: {{mahnbetrag}}"},"config":{"showTitle":true,"title":"Zahlbetrag","showBox":true}},{"id":"seed-pay","type":"payment","order":6,"data":{"paymentMethod":"Banküberweisung","bankName":"{{bank_name}}","iban":"{{iban}}","bic":"{{bic}}","reference":"{{verwendungszweck}}"},"config":{"showBic":true}},{"id":"seed-foot","type":"footer","order":7,"data":{"text":"","website":"{{website}}","registrationNumber":"","taxNumber":"{{ust_id}}"},"config":{"layout":"centered"}}]'
FROM (SELECT DISTINCT tenant_id FROM invoice_template) t
WHERE NOT EXISTS (SELECT 1 FROM invoice_template d
                  WHERE d.tenant_id = t.tenant_id AND d.document_type_id = 7);
