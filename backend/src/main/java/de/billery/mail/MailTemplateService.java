package de.billery.mail;

import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.data.Dunning;
import de.billery.data.Invoice;
import de.billery.document.DocumentType;
import de.billery.document.DunningStage;
import de.billery.repository.DunningRepository;
import de.billery.repository.UserSettingsRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Subject and text of the mails to customers, one pair per kind of document, with {@code
 * {{variables}}} (the same as in the document templates). Kept in {@code user_settings} ({@code
 * mail_<kind>_subject}, {@code mail_<kind>_text}); a kind without stored text uses the defaults
 * below. The send dialog starts from them, and the user may change the text before sending.
 */
@Service
public class MailTemplateService {

  /** Longest subject. */
  static final int MAX_SUBJECT = 200;

  /** Longest text. */
  static final int MAX_TEXT = 20_000;

  private static final String GREETING = "Guten Tag {{kunde}},\n\n";
  private static final String CLOSING = "\n\nMit freundlichen Grüßen\n{{firma}}";

  private final UserSettingsRepository settings;
  private final DunningRepository dunnings;

  /** The kinds of document that have a template of their own. */
  public enum Kind {
    /** Invoices, partial and final invoices. */
    INVOICE(
        "invoice",
        "Rechnung {{rechnungsnummer}} von {{firma}}",
        GREETING
            + "anbei erhalten Sie unsere Rechnung {{rechnungsnummer}} vom {{rechnungsdatum}} über"
            + " {{betrag}}.\nBitte überweisen Sie den Betrag bis zum {{faelligkeitsdatum}}."
            + CLOSING),
    /** Credit notes (cancellations). */
    CREDIT_NOTE(
        "credit_note",
        "Stornorechnung {{rechnungsnummer}} von {{firma}}",
        GREETING
            + "anbei erhalten Sie die Stornorechnung {{rechnungsnummer}} vom {{rechnungsdatum}}."
            + CLOSING),
    /** Offers. */
    OFFER(
        "offer",
        "Angebot {{rechnungsnummer}} von {{firma}}",
        GREETING
            + "anbei erhalten Sie unser Angebot {{rechnungsnummer}} vom {{rechnungsdatum}} über"
            + " {{betrag}}.\nWir freuen uns auf Ihre Rückmeldung."
            + CLOSING),
    /** Cost calculations. */
    COST_CALCULATION(
        "cost_calculation",
        "Kostenberechnung {{rechnungsnummer}} von {{firma}}",
        GREETING
            + "anbei erhalten Sie unsere Kostenberechnung {{rechnungsnummer}} vom"
            + " {{rechnungsdatum}} über {{betrag}}."
            + CLOSING),
    /** Payment reminders (Zahlungserinnerung, #70). */
    REMINDER(
        "reminder",
        "Zahlungserinnerung zur Rechnung {{bezug_rechnungsnummer}}",
        GREETING
            + "sicher ist es Ihrer Aufmerksamkeit entgangen: Unsere Rechnung"
            + " {{bezug_rechnungsnummer}} vom {{bezug_rechnungsdatum}} über {{offener_betrag}} war"
            + " am {{bezug_faelligkeitsdatum}} fällig.\nBitte überweisen Sie den Betrag bis zum"
            + " {{faelligkeitsdatum}}. Sollte sich Ihre Zahlung mit diesem Schreiben überschnitten"
            + " haben, betrachten Sie es bitte als gegenstandslos."
            + CLOSING),
    /** First dunning letters (#70). */
    DUNNING_1(
        "dunning_1",
        "1. Mahnung zur Rechnung {{bezug_rechnungsnummer}}",
        GREETING
            + "leider konnten wir zu unserer Rechnung {{bezug_rechnungsnummer}} vom"
            + " {{bezug_rechnungsdatum}} noch keinen Zahlungseingang feststellen. Anbei erhalten Sie"
            + " unsere 1. Mahnung über {{mahnbetrag}}.\nBitte überweisen Sie den Betrag bis zum"
            + " {{faelligkeitsdatum}}."
            + CLOSING),
    /** Second dunning letters (#70). */
    DUNNING_2(
        "dunning_2",
        "2. Mahnung zur Rechnung {{bezug_rechnungsnummer}}",
        GREETING
            + "trotz unserer Mahnung ist die Rechnung {{bezug_rechnungsnummer}} vom"
            + " {{bezug_rechnungsdatum}} weiterhin offen. Anbei erhalten Sie unsere 2. Mahnung über"
            + " {{mahnbetrag}}.\nBitte überweisen Sie den Betrag bis spätestens"
            + " {{faelligkeitsdatum}}."
            + CLOSING);

    private final String apiKey;
    private final String defaultSubject;
    private final String defaultText;

    Kind(String key, String defaultSubject, String defaultText) {
      this.apiKey = key;
      this.defaultSubject = defaultSubject;
      this.defaultText = defaultText;
    }

    /**
     * @return the name in the API and in the setting keys
     */
    public String key() {
      return apiKey;
    }

    /**
     * @param documentTypeId a document type
     * @return the kind of its template
     */
    public static Kind forDocumentType(int documentTypeId) {
      return switch (documentTypeId) {
        case DocumentType.OFFER -> OFFER;
        case DocumentType.COST_CALCULATION -> COST_CALCULATION;
        case DocumentType.CREDIT_NOTE -> CREDIT_NOTE;
        default -> INVOICE;
      };
    }

    /**
     * @param stage a dunning stage
     * @return the kind of its template
     */
    public static Kind forDunningStage(DunningStage stage) {
      return switch (stage) {
        case REMINDER -> REMINDER;
        case FIRST -> DUNNING_1;
        case SECOND -> DUNNING_2;
      };
    }
  }

  /**
   * One template.
   *
   * @param subject the subject with variables
   * @param text the text with variables
   */
  public record Template(String subject, String text) {}

  /**
   * @param settings where the templates are stored
   * @param dunnings the stage of a dunning letter, which picks its template
   */
  public MailTemplateService(UserSettingsRepository settings, DunningRepository dunnings) {
    this.settings = settings;
    this.dunnings = dunnings;
  }

  /**
   * The template for mailing a document: by its type, and for a dunning letter by its stage.
   *
   * @param doc the document
   * @return its template (stored, or the default)
   */
  public Template templateFor(Invoice doc) {
    if (doc.getDocumentTypeId() == DocumentType.DUNNING) {
      Dunning dunning = dunnings.findById(doc.getId());
      if (dunning != null) {
        return template(Kind.forDunningStage(dunning.stage()));
      }
    }
    return template(Kind.forDocumentType(doc.getDocumentTypeId()));
  }

  /**
   * @param kind the kind of document
   * @return its template (stored, or the default)
   */
  public Template template(Kind kind) {
    return new Template(
        settings.getSetting(subjectKey(kind), kind.defaultSubject),
        settings.getSetting(textKey(kind), kind.defaultText));
  }

  /**
   * @return every kind's template, keyed by {@link Kind#key()}
   */
  public Map<String, Template> all() {
    Map<String, Template> all = new LinkedHashMap<>();
    for (Kind kind : Kind.values()) {
      all.put(kind.key(), template(kind));
    }
    return all;
  }

  /**
   * Stores the templates that are given; kinds that are missing stay as they are.
   *
   * @param templates templates keyed by {@link Kind#key()}
   * @return every kind's template afterwards
   * @throws BadRequestException for an unknown kind or a subject or text that is too long
   */
  public Map<String, Template> save(Map<String, Template> templates) {
    if (templates == null) {
      throw new BadRequestException(ErrorCode.MAIL_TEMPLATES_MISSING.with());
    }
    Map<Kind, Template> checked = new LinkedHashMap<>();
    for (Map.Entry<String, Template> entry : templates.entrySet()) {
      Kind kind = null;
      for (Kind k : Kind.values()) {
        if (k.key().equals(entry.getKey())) {
          kind = k;
        }
      }
      if (kind == null || entry.getValue() == null) {
        throw new BadRequestException(ErrorCode.MAIL_TEMPLATE_UNKNOWN.with("kind", entry.getKey()));
      }
      checked.put(kind, check(entry.getValue()));
    }
    checked.forEach(
        (kind, template) -> {
          settings.updateSetting(subjectKey(kind), template.subject());
          settings.updateSetting(textKey(kind), template.text());
        });
    return all();
  }

  /**
   * Checks a subject and text typed by the user (template or the send dialog).
   *
   * @param template subject and text
   * @return the same, trimmed
   * @throws BadRequestException if the subject is empty, too long or has line breaks, or the text
   *     is too long
   */
  static Template check(Template template) {
    String subject = template.subject() == null ? "" : template.subject().trim();
    String text = template.text() == null ? "" : template.text();
    if (subject.isEmpty() || subject.length() > MAX_SUBJECT) {
      throw new BadRequestException(ErrorCode.MAIL_TEMPLATE_SUBJECT.with("max", MAX_SUBJECT));
    }
    if (MailAddresses.hasControlCharacters(subject)) {
      throw new BadRequestException(ErrorCode.MAIL_TEMPLATE_SUBJECT_LINEBREAK.with());
    }
    if (text.length() > MAX_TEXT) {
      throw new BadRequestException(ErrorCode.MAIL_TEMPLATE_TEXT_TOO_LONG.with());
    }
    return new Template(subject, text);
  }

  private static String subjectKey(Kind kind) {
    return "mail_" + kind.key() + "_subject";
  }

  private static String textKey(Kind kind) {
    return "mail_" + kind.key() + "_text";
  }
}
