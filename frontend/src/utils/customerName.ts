/**
 * The name a customer is shown by (#119), the same rule as `Customer.getDisplayName()` in the
 * backend: the company name of a company, "First Last" of a person. The backend sends it as
 * `displayName`; the rule applies too to a customer being edited (the form, before it is saved).
 */

/** The fields the name is made of; every API shape of a customer has them. */
export interface NamedCustomer {
  customerType?: string | null
  companyName?: string | null
  firstName?: string | null
  lastName?: string | null
}

/** "First Last" without stray spaces. */
function personName(customer: NamedCustomer): string {
  return [customer.firstName, customer.lastName].map(part => (part ?? '').trim()).filter(Boolean).join(' ')
}

/** Whether the customer is a company. */
export function isCompany(customer: NamedCustomer | null | undefined): boolean {
  return customer?.customerType === 'COMPANY'
}

/** The company name of a company, "First Last" of a person, '' for none. */
export function customerDisplayName(customer: NamedCustomer | null | undefined): string {
  if (!customer) return ''
  return isCompany(customer) ? (customer.companyName ?? '').trim() : personName(customer)
}

/** The contact person of a company ("First Last"); a person has none. */
export function customerContactName(customer: NamedCustomer | null | undefined): string {
  return customer && isCompany(customer) ? personName(customer) : ''
}
