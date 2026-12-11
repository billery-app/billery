/**
 * The accounts of the DATEV export (#73) and DATEV's suggestions for them, as the backend's
 * `DatevSettingsService.SUGGESTED` (change both together): the revenue account per tax case and the
 * bank account of payments, for four-digit G/L accounts.
 */

/** The account fields of the DATEV settings, in the order of the forms. */
export type DatevAccountKey =
  | 'revenueStandard19' | 'revenueStandard7' | 'revenueReverseCharge'
  | 'revenueTaxExempt' | 'revenueSmallBusiness' | 'bankAccount'

export const DATEV_ACCOUNTS: readonly DatevAccountKey[] = [
  'revenueStandard19', 'revenueStandard7', 'revenueReverseCharge', 'revenueTaxExempt', 'revenueSmallBusiness', 'bankAccount'
]

/** DATEV's standard charts with their suggested accounts, in the order of {@link DATEV_ACCOUNTS}. */
export const DATEV_SUGGESTED: Readonly<Record<string, readonly string[]>> = {
  SKR03: ['8400', '8300', '8337', '8100', '8192', '1200'],
  SKR04: ['4400', '4300', '4337', '4100', '4184', '1800']
}

/** The names of the charts; the same in every language. */
export const DATEV_CHARTS = Object.keys(DATEV_SUGGESTED)

/**
 * Puts the suggestions of a chart into the account fields of a settings object.
 * @param target the settings, changed in place
 * @param chart `SKR03` or `SKR04`; anything else changes nothing
 */
export function suggestDatevAccounts(target: Partial<Record<DatevAccountKey, string>>, chart: string | undefined): void {
  const suggested = DATEV_SUGGESTED[chart ?? 'SKR03']
  if (!suggested) return
  DATEV_ACCOUNTS.forEach((account, i) => { target[account] = suggested[i] })
}
