package de.billery.datev;

import de.billery.api.dto.DatevSettingsDto;
import de.billery.api.error.BadRequestException;
import de.billery.repository.UserSettingsRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settings → Steuerberater (DATEV) (#73), stored as {@code datev.*} keys of {@code user_settings}
 * (so the company export carries them). Without stored values the settings are the suggestions of
 * SKR03 and no consultant or client number; the export refuses until both are given.
 *
 * <p>The suggested revenue accounts are those of the DATEV charts SKR03 / SKR04 for four-digit G/L
 * accounts (19 %: 8400 / 4400, 7 %: 8300 / 4300, § 13b UStG: 8337 / 4337, VAT-exempt: 8100 / 4100,
 * Kleinunternehmer from 2026: 8192 / 4184) and the bank account payments are booked to (1200 /
 * 1800). They are suggestions: offices map their clients differently, so every account can be
 * changed.
 */
@Service
public class DatevSettingsService {

  /**
   * The suggested revenue accounts and the bank account per chart, in the order of the DTO; the SPA
   * has the same in {@code utils/datevAccounts.ts} (change both).
   */
  static final Map<String, String[]> SUGGESTED =
      Map.of(
          "SKR03", new String[] {"8400", "8300", "8337", "8100", "8192", "1200"},
          "SKR04", new String[] {"4400", "4300", "4337", "4100", "4184", "1800"});

  private static final String PREFIX = "datev.";
  private static final Pattern DIGITS = Pattern.compile("\\d+");

  private final UserSettingsRepository settings;
  private final TransactionTemplate transactions;

  /**
   * @param settings where the settings are stored
   * @param transactions stores all keys in one transaction
   */
  public DatevSettingsService(UserSettingsRepository settings, TransactionTemplate transactions) {
    this.settings = settings;
    this.transactions = transactions;
  }

  /**
   * @return the stored settings, the suggestions where nothing is stored
   */
  public DatevSettingsDto get() {
    String chart = value("chartOfAccounts", "SKR03");
    String[] suggested = SUGGESTED.getOrDefault(chart, SUGGESTED.get("SKR03"));
    return new DatevSettingsDto(
        number(value("consultantNumber", "")),
        number(value("clientNumber", "")),
        number(value("fiscalYearStartMonth", "1")),
        number(value("accountLength", "4")),
        chart,
        value("revenueStandard19", suggested[0]),
        value("revenueStandard7", suggested[1]),
        value("revenueReverseCharge", suggested[2]),
        value("revenueTaxExempt", suggested[3]),
        value("revenueSmallBusiness", suggested[4]),
        value("bankAccount", suggested[5]));
  }

  /**
   * Checks and stores the settings.
   *
   * @param dto the settings; consultant and client number may stay empty
   * @return the settings afterwards
   * @throws BadRequestException (400) for a value outside its range or an account that does not fit
   *     the account length
   */
  public DatevSettingsDto save(DatevSettingsDto dto) {
    DatevSettingsDto checked = check(dto);
    Map<String, String> values = new LinkedHashMap<>();
    values.put("consultantNumber", text(checked.consultantNumber()));
    values.put("clientNumber", text(checked.clientNumber()));
    values.put("fiscalYearStartMonth", text(checked.fiscalYearStartMonth()));
    values.put("accountLength", text(checked.accountLength()));
    values.put("chartOfAccounts", checked.chartOfAccounts());
    values.put("revenueStandard19", checked.revenueStandard19());
    values.put("revenueStandard7", checked.revenueStandard7());
    values.put("revenueReverseCharge", checked.revenueReverseCharge());
    values.put("revenueTaxExempt", checked.revenueTaxExempt());
    values.put("revenueSmallBusiness", checked.revenueSmallBusiness());
    values.put("bankAccount", checked.bankAccount());
    transactions.executeWithoutResult(
        status -> values.forEach((key, value) -> settings.updateSetting(PREFIX + key, value)));
    return get();
  }

  /** The settings with defaults filled in and every value checked. */
  static DatevSettingsDto check(DatevSettingsDto dto) {
    Integer consultant = dto.consultantNumber();
    if (consultant != null && (consultant < 1001 || consultant > 9_999_999)) {
      throw new BadRequestException(DatevErrorCode.DATEV_CONSULTANT_NUMBER.with());
    }
    Integer client = dto.clientNumber();
    if (client != null && (client < 1 || client > 99_999)) {
      throw new BadRequestException(DatevErrorCode.DATEV_CLIENT_NUMBER.with());
    }
    int month = dto.fiscalYearStartMonth() == null ? 1 : dto.fiscalYearStartMonth();
    if (month < 1 || month > 12) {
      throw new BadRequestException(DatevErrorCode.DATEV_FISCAL_YEAR.with());
    }
    int length = dto.accountLength() == null ? 4 : dto.accountLength();
    if (length < 4 || length > 8) {
      throw new BadRequestException(DatevErrorCode.DATEV_ACCOUNT_LENGTH.with());
    }
    String chart = dto.chartOfAccounts() == null ? "SKR03" : dto.chartOfAccounts();
    if (!SUGGESTED.containsKey(chart)) {
      throw new BadRequestException(DatevErrorCode.DATEV_CHART.with());
    }
    String[] suggested = SUGGESTED.get(chart);
    return new DatevSettingsDto(
        consultant,
        client,
        month,
        length,
        chart,
        account(dto.revenueStandard19(), suggested[0], length),
        account(dto.revenueStandard7(), suggested[1], length),
        account(dto.revenueReverseCharge(), suggested[2], length),
        account(dto.revenueTaxExempt(), suggested[3], length),
        account(dto.revenueSmallBusiness(), suggested[4], length),
        account(dto.bankAccount(), suggested[5], length));
  }

  /** A G/L account: digits, at most the account length, not 0; empty means the suggestion. */
  private static String account(String value, String suggestion, int length) {
    String account = value == null || value.isBlank() ? suggestion : value.strip();
    if (!DIGITS.matcher(account).matches()
        || account.length() > length
        || Long.parseLong(account) == 0) {
      throw new BadRequestException(
          DatevErrorCode.DATEV_ACCOUNT.with("account", account, "length", length));
    }
    return account;
  }

  private String value(String key, String fallback) {
    String value = settings.getSetting(PREFIX + key, null);
    return value == null || value.isBlank() ? fallback : value;
  }

  private static Integer number(String value) {
    return value == null || value.isBlank() ? null : Integer.valueOf(value);
  }

  private static String text(Integer value) {
    return value == null ? "" : String.valueOf(value);
  }
}
