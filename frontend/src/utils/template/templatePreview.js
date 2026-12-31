
import { SMALL_BUSINESS_NOTICE } from '../documents/vat.ts'

export const SAMPLE_DATA = {
  firma: 'Musterfirma GmbH',
  adresse: 'Musterstraße 1\n12345 Musterstadt',
  telefon: '+49 123 456789',
  email: 'info@musterfirma.de',
  website: 'www.musterfirma.de',
  ust_id: 'DE123456789',
  
  kunde: 'Anna Müller',
  kunde_ansprechpartner: 'Jonas Beispiel',
  kunde_strasse: 'Beispielweg 5',
  kunde_plz_ort: '54321 Beispielstadt',
  kunde_email: 'anna@example.de',
  kunde_telefon: '+49 987 654321',
  
  rechnungsnummer: 'RE-2025-001',
  rechnungsdatum: '2025-01-15',
  faelligkeitsdatum: '2025-02-15',
  gueltig_bis: '2025-02-15',
  leistungsdatum: '10.01.2025',
  leistungszeitraum: '10.01.2025 – 12.01.2025',
  notizen: 'Hier können zusätzliche Hinweise oder Notizen stehen.',
  kleinunternehmer_hinweis: SMALL_BUSINESS_NOTICE,
  
  netto: 1000,
  steuersatz: 19,
  steuer: 190,
  betrag: 1190,
  rabatt: 0,
  waehrung: 'EUR',
  
  bank_name: 'Commerzbank',
  iban: 'DE89 3704 0044 0532 0130 00',
  bic: 'COBADEFFXXX',
  verwendungszweck: 'RE-2025-001',
  skonto_prozent: '2',
  skonto_tage: '10',
  skonto_frist: '25.01.2025',
  skonto_hinweis: 'Bei Zahlung bis 25.01.2025 gewähren wir 2 % Skonto.',

  // payment reminders and dunning letters (#70)
  mahnstufe: '1. Mahnung',
  offener_betrag: '1.190,00 €',
  mahngebuehr: '5,00 €',
  bisherige_mahngebuehren: '2,50 €',
  mahnbetrag: '1.197,50 €',
  bezug_rechnungsnummer: 'RE-2025-001',
  bezug_rechnungsdatum: '15.01.2025',
  bezug_faelligkeitsdatum: '15.02.2025'
}
