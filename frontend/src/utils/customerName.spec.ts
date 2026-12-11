// @vitest-environment node -- pure logic, no DOM: faster without jsdom (#84)
import { describe, expect, it } from 'vitest'
import { customerContactName, customerDisplayName, isCompany } from './customerName.ts'

describe('customerDisplayName', () => {
  it('shows a person by first and last name', () => {
    expect(customerDisplayName({ firstName: ' Max ', lastName: 'Müller' })).toBe('Max Müller')
    expect(customerDisplayName({ customerType: 'PERSON', firstName: 'Max', lastName: null })).toBe('Max')
    expect(customerContactName({ firstName: 'Max', lastName: 'Müller' })).toBe('')
  })

  it('shows a company by its name and keeps first and last name as its contact person', () => {
    const company = { customerType: 'COMPANY', companyName: 'Müller Bau GmbH ', firstName: 'Max', lastName: 'Müller' }
    expect(isCompany(company)).toBe(true)
    expect(customerDisplayName(company)).toBe('Müller Bau GmbH')
    expect(customerContactName(company)).toBe('Max Müller')
    expect(customerContactName({ ...company, firstName: '', lastName: '' })).toBe('')
  })

  it('has nothing to show without a customer', () => {
    expect(customerDisplayName(null)).toBe('')
    expect(customerContactName(undefined)).toBe('')
  })
})
