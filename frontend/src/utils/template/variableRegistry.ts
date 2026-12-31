import { t } from '../../i18n/index.js'

/**
 * The template variables (`{{firma}}`, …): their German ids, types and categories, the labels and
 * picker groups in the interface language (TypeScript since #39, step 3). The sample values of the
 * editor preview are `SAMPLE_DATA` (`templatePreview.js`).
 */

export const VARIABLE_TYPES = {
  STRING: 'string',
  NUMBER: 'number',
  DATE: 'date',
  ARRAY: 'array',
  OBJECT: 'object',
  BOOLEAN: 'boolean'
} as const

export type VariableType = typeof VARIABLE_TYPES[keyof typeof VARIABLE_TYPES]

/** Group of the variable picker; its heading is `variables.groups.<category>`. */
export type VariableCategory = 'Company' | 'Client' | 'Invoice' | 'Totals' | 'Payment' | 'Dunning'

/** One variable; `label` reads the message files, so it follows the interface language. */
export interface VariableDefinition {
  readonly name: string
  readonly type: VariableType
  readonly category: VariableCategory
  readonly label: string
}

function variable(name: string, type: VariableType, category: VariableCategory): VariableDefinition {
  return {
    name,
    type,
    category,
    get label() {
      return getVariableLabel(name)
    }
  }
}

export const VARIABLE_REGISTRY: readonly VariableDefinition[] = [
  variable('firma', VARIABLE_TYPES.STRING, 'Company'),
  variable('adresse', VARIABLE_TYPES.STRING, 'Company'),
  variable('telefon', VARIABLE_TYPES.STRING, 'Company'),
  variable('email', VARIABLE_TYPES.STRING, 'Company'),
  variable('website', VARIABLE_TYPES.STRING, 'Company'),
  variable('ust_id', VARIABLE_TYPES.STRING, 'Company'),
  variable('kunde', VARIABLE_TYPES.STRING, 'Client'),
  // the contact person of a company customer (#119); empty for a private customer
  variable('kunde_ansprechpartner', VARIABLE_TYPES.STRING, 'Client'),
  variable('kunde_strasse', VARIABLE_TYPES.STRING, 'Client'),
  variable('kunde_plz_ort', VARIABLE_TYPES.STRING, 'Client'),
  variable('kunde_email', VARIABLE_TYPES.STRING, 'Client'),
  variable('kunde_telefon', VARIABLE_TYPES.STRING, 'Client'),
  variable('rechnungsnummer', VARIABLE_TYPES.STRING, 'Invoice'),
  variable('rechnungsdatum', VARIABLE_TYPES.DATE, 'Invoice'),
  variable('faelligkeitsdatum', VARIABLE_TYPES.DATE, 'Invoice'),
  variable('gueltig_bis', VARIABLE_TYPES.DATE, 'Invoice'),
  variable('leistungsdatum', VARIABLE_TYPES.DATE, 'Invoice'),
  variable('leistungszeitraum', VARIABLE_TYPES.STRING, 'Invoice'),
  variable('notizen', VARIABLE_TYPES.STRING, 'Invoice'),
  variable('kleinunternehmer_hinweis', VARIABLE_TYPES.STRING, 'Invoice'),
  variable('netto', VARIABLE_TYPES.NUMBER, 'Totals'),
  variable('steuersatz', VARIABLE_TYPES.NUMBER, 'Totals'),
  variable('steuer', VARIABLE_TYPES.NUMBER, 'Totals'),
  variable('betrag', VARIABLE_TYPES.NUMBER, 'Totals'),
  variable('rabatt', VARIABLE_TYPES.NUMBER, 'Totals'),
  variable('waehrung', VARIABLE_TYPES.STRING, 'Totals'),
  variable('bank_name', VARIABLE_TYPES.STRING, 'Payment'),
  variable('iban', VARIABLE_TYPES.STRING, 'Payment'),
  variable('bic', VARIABLE_TYPES.STRING, 'Payment'),
  variable('verwendungszweck', VARIABLE_TYPES.STRING, 'Payment'),
  // Skonto (#142); empty when neither customer nor company configures one
  variable('skonto_prozent', VARIABLE_TYPES.NUMBER, 'Payment'),
  variable('skonto_tage', VARIABLE_TYPES.NUMBER, 'Payment'),
  variable('skonto_frist', VARIABLE_TYPES.DATE, 'Payment'),
  variable('skonto_hinweis', VARIABLE_TYPES.STRING, 'Payment'),
  // filled on payment reminders and dunning letters only (#70); empty on other documents
  variable('mahnstufe', VARIABLE_TYPES.STRING, 'Dunning'),
  variable('offener_betrag', VARIABLE_TYPES.NUMBER, 'Dunning'),
  variable('mahngebuehr', VARIABLE_TYPES.NUMBER, 'Dunning'),
  variable('bisherige_mahngebuehren', VARIABLE_TYPES.NUMBER, 'Dunning'),
  variable('mahnbetrag', VARIABLE_TYPES.NUMBER, 'Dunning'),
  variable('bezug_rechnungsnummer', VARIABLE_TYPES.STRING, 'Dunning'),
  variable('bezug_rechnungsdatum', VARIABLE_TYPES.DATE, 'Dunning'),
  variable('bezug_faelligkeitsdatum', VARIABLE_TYPES.DATE, 'Dunning')
]

/**
 * Label of a variable in the interface language (`variables.labels.<name>`); the variable names
 * themselves stay German ids in every language (#15).
 * @returns the label, or the name for an unknown variable
 */
export function getVariableLabel(name: string): string {
  return VARIABLE_REGISTRY.some(v => v.name === name) ? t(`variables.labels.${name}`) : name
}

/**
 * Variables with an unambiguous chip label (`variables.chips.<name>`): the picker and the chips in
 * text fields show it instead of the bare label, so "E-Mail" of the company and of the customer
 * cannot be confused.
 */
const CHIP_LABELS: ReadonlySet<string> = new Set([
  'firma', 'adresse', 'telefon', 'email', 'website', 'ust_id',
  'kunde', 'kunde_ansprechpartner', 'kunde_strasse', 'kunde_plz_ort', 'kunde_email', 'kunde_telefon'
])

/**
 * Variables the PDF renderer resolves to empty text today (the company data
 * has no bank name or BIC). They stay valid in old templates but are not
 * offered in the picker.
 */
const HIDDEN_VARIABLES: ReadonlySet<string> = new Set(['bank_name', 'bic'])

/**
 * English aliases the PDF renderer also resolves
 * (`TemplateVariables.replace`); valid in stored templates.
 */
const ALIASES: Readonly<Record<string, string>> = {
  company_name: 'firma',
  company_address: 'adresse',
  company_phone: 'telefon',
  company_email: 'email',
  company_website: 'website',
  company_tax_id: 'ust_id',
  client_name: 'kunde',
  client_address: 'kunde_strasse',
  client_email: 'kunde_email',
  client_phone: 'kunde_telefon',
  invoice_number: 'rechnungsnummer',
  invoice_date: 'rechnungsdatum',
  due_date: 'faelligkeitsdatum',
  net_amount: 'netto',
  tax_rate: 'steuersatz',
  tax_amount: 'steuer',
  gross_amount: 'betrag',
  discount: 'rabatt',
  currency: 'waehrung',
  notes: 'notizen'
}

/**
 * Canonical name of a variable (aliases map to their German name).
 */
export function canonicalVariableName(name: string): string {
  return ALIASES[name] || name
}

/**
 * Whether the PDF renderer knows the variable (German name or alias).
 */
export function isKnownVariable(name: string): boolean {
  const canonical = canonicalVariableName(name)
  return VARIABLE_REGISTRY.some(v => v.name === canonical)
}

/**
 * Label shown on a variable chip; unknown names are shown as they are.
 */
export function getChipLabel(name: string): string {
  const canonical = canonicalVariableName(name)
  return CHIP_LABELS.has(canonical) ? t(`variables.chips.${canonical}`) : getVariableLabel(canonical)
}

/** One group of the variable picker: its heading and the chip labels of its variables. */
export interface PickerGroup {
  key: VariableCategory
  label: string
  variables: { name: string, label: string }[]
}

/**
 * Variables offered in the picker, grouped under translated headings, in
 * registry order.
 */
export function getPickerGroups(): PickerGroup[] {
  const groups: PickerGroup[] = []
  for (const variable of VARIABLE_REGISTRY) {
    if (HIDDEN_VARIABLES.has(variable.name)) continue
    let group = groups.find(g => g.key === variable.category)
    if (!group) {
      group = { key: variable.category, label: t(`variables.groups.${variable.category}`), variables: [] }
      groups.push(group)
    }
    group.variables.push({ name: variable.name, label: getChipLabel(variable.name) })
  }
  return groups
}
