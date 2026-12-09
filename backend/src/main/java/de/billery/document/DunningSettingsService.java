package de.billery.document;

import de.billery.api.dto.DunningStageSettings;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.DunningErrorCode;
import de.billery.repository.UserSettingsRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The defaults per dunning stage (#70): fee, payment period and letter text. They only prefill the
 * dialog that creates a dunning; a dunning stores its own values. Kept in {@code user_settings}
 * ({@code dunning_stage<N>_fee}, {@code _days}, {@code _text}); a stage without stored values uses
 * the defaults below (no fee, 7 days, a German letter).
 */
@Service
public class DunningSettingsService {

  /** Longest payment period. */
  static final int MAX_DAYS = 365;

  /** Payment period without stored setting. */
  static final int DEFAULT_DAYS = 7;

  private static final String GREETING = "Guten Tag {{kunde}},\n\n";
  private static final String CLOSING = "\n\nMit freundlichen Grüßen\n{{firma}}";

  private final UserSettingsRepository settings;
  private final TransactionTemplate transactions;

  /**
   * Creates the service.
   *
   * @param settings where the defaults are stored
   * @param transactions stores all stages together
   */
  public DunningSettingsService(UserSettingsRepository settings, TransactionTemplate transactions) {
    this.settings = settings;
    this.transactions = transactions;
  }

  /**
   * @return the defaults of every stage, lowest first
   */
  public List<DunningStageSettings> all() {
    List<DunningStageSettings> all = new ArrayList<>();
    for (DunningStage stage : DunningStage.values()) {
      all.add(
          new DunningStageSettings(
              stage.level(),
              fee(settings.getSetting(key(stage, "fee"), "0.00")),
              days(settings.getSetting(key(stage, "days"), String.valueOf(DEFAULT_DAYS))),
              settings.getSetting(key(stage, "text"), defaultText(stage))));
    }
    return all;
  }

  /**
   * Stores the given stages; stages that are missing stay as they are.
   *
   * @param stages the defaults
   * @return the defaults of every stage afterwards
   * @throws BadRequestException for an unknown stage, an invalid fee or period, or a text that is
   *     too long
   */
  public List<DunningStageSettings> save(List<DunningStageSettings> stages) {
    if (stages == null) {
      throw new BadRequestException(DunningErrorCode.REQUEST_MISSING.with());
    }
    for (DunningStageSettings s : stages) {
      if (s == null || DunningStage.fromLevel(s.stage()) == null) {
        throw new BadRequestException(DunningErrorCode.STAGE_INVALID.with());
      }
      DunningService.checkedFee(s.fee());
      if (s.days() < 1 || s.days() > MAX_DAYS) {
        throw new BadRequestException(DunningErrorCode.DAYS_INVALID.with("max", MAX_DAYS));
      }
      if (s.text() != null && s.text().length() > DunningService.MAX_TEXT) {
        throw new BadRequestException(
            DunningErrorCode.TEXT_TOO_LONG.with("max", DunningService.MAX_TEXT));
      }
    }
    transactions.executeWithoutResult(
        status -> {
          for (DunningStageSettings s : stages) {
            DunningStage stage = DunningStage.fromLevel(s.stage());
            settings.updateSetting(
                key(stage, "fee"), DunningService.checkedFee(s.fee()).toPlainString());
            settings.updateSetting(key(stage, "days"), String.valueOf(s.days()));
            settings.updateSetting(key(stage, "text"), s.text() == null ? "" : s.text());
          }
        });
    return all();
  }

  private static String key(DunningStage stage, String field) {
    return "dunning_stage" + stage.level() + "_" + field;
  }

  /** A stored fee, or none if the stored value is unreadable. */
  private static BigDecimal fee(String stored) {
    try {
      return new BigDecimal(stored).setScale(2, java.math.RoundingMode.HALF_UP);
    } catch (NumberFormatException e) {
      return BigDecimal.ZERO.setScale(2);
    }
  }

  /** A stored period, or the default if the stored value is unreadable. */
  private static int days(String stored) {
    try {
      return Integer.parseInt(stored);
    } catch (NumberFormatException e) {
      return DEFAULT_DAYS;
    }
  }

  /**
   * The built-in letter text of a stage.
   *
   * @param stage the stage
   * @return the German text with variables
   */
  static String defaultText(DunningStage stage) {
    return switch (stage) {
      case REMINDER ->
          GREETING
              + "sicher ist es Ihrer Aufmerksamkeit entgangen, dass unsere Rechnung"
              + " {{bezug_rechnungsnummer}} vom {{bezug_rechnungsdatum}} über {{offener_betrag}}"
              + " noch offen ist. Sie war am {{bezug_faelligkeitsdatum}} fällig.\n\nBitte"
              + " überweisen Sie den Betrag bis zum {{faelligkeitsdatum}}. Sollte sich Ihre"
              + " Zahlung mit diesem Schreiben überschnitten haben, betrachten Sie es bitte als"
              + " gegenstandslos."
              + CLOSING;
      case FIRST ->
          GREETING
              + "trotz Fälligkeit am {{bezug_faelligkeitsdatum}} konnten wir zu unserer Rechnung"
              + " {{bezug_rechnungsnummer}} vom {{bezug_rechnungsdatum}} noch keinen"
              + " Zahlungseingang feststellen.\n\nBitte überweisen Sie den offenen Betrag"
              + " zuzüglich Mahngebühr, insgesamt {{mahnbetrag}}, bis zum {{faelligkeitsdatum}}."
              + CLOSING;
      case SECOND ->
          GREETING
              + "unsere Rechnung {{bezug_rechnungsnummer}} vom {{bezug_rechnungsdatum}} ist trotz"
              + " unserer Mahnung weiterhin offen.\n\nBitte überweisen Sie den Gesamtbetrag von"
              + " {{mahnbetrag}} bis spätestens {{faelligkeitsdatum}}. Nach Ablauf dieser Frist"
              + " behalten wir uns weitere Schritte vor."
              + CLOSING;
    };
  }
}
