package de.billery.api.dto;

/**
 * Settings → Steuerberater (DATEV) (#73): what the header of a DATEV booking batch needs and which
 * revenue account each tax case is booked to. The adviser's office gives consultant and client
 * number, the account length and the chart of accounts; the accounts are suggestions of the chart
 * and may differ per office.
 *
 * @param consultantNumber Beraternummer (1001 to 9999999), or null while not configured
 * @param clientNumber Mandantennummer (1 to 99999), or null while not configured
 * @param fiscalYearStartMonth the month the fiscal year starts with (1 to 12)
 * @param accountLength Sachkontenlänge (4 to 8); customer accounts have one digit more
 * @param chartOfAccounts {@code SKR03} or {@code SKR04}
 * @param revenueStandard19 revenue at 19 %
 * @param revenueStandard7 revenue at 7 %
 * @param revenueReverseCharge revenue whose VAT the customer owes (§ 13b UStG)
 * @param revenueTaxExempt VAT-exempt revenue (§ 4 UStG)
 * @param revenueSmallBusiness revenue of a Kleinunternehmer (§ 19 UStG)
 * @param bankAccount the bank account payments arrive on (SKR03 1200, SKR04 1800)
 */
public record DatevSettingsDto(
    Integer consultantNumber,
    Integer clientNumber,
    Integer fiscalYearStartMonth,
    Integer accountLength,
    String chartOfAccounts,
    String revenueStandard19,
    String revenueStandard7,
    String revenueReverseCharge,
    String revenueTaxExempt,
    String revenueSmallBusiness,
    String bankAccount) {}
