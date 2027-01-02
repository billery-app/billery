package de.billery.export;

import de.billery.TestWiring;
import de.billery.data.MailAccount;
import de.billery.data.Owner;
import de.billery.numbering.NumberSchemeService;
import de.billery.numbering.NumberSchemeService.SchemeChange;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The company data of the #75 tests: an owner whose every field has a distinct value, six number
 * series that differ in every respect, a sender account, and the secrets that must never reach the
 * Verfahrensdokumentation. Values do not overlap, so a check can tell which field a paragraph
 * carries.
 */
public final class ProcedureFixture {

  public static final String FIRST_NAME = "Hanna";
  public static final String LAST_NAME = "Kowalski";
  public static final String COMPANY = "Nordlicht Werkstätten";
  public static final String COMPANY_TYPE = "GmbH";
  public static final String STREET = "Alsterweg";
  public static final int HOUSE_NUMBER = 42;
  public static final String POSTAL_CODE = "20095";
  public static final String CITY = "Hamburg";
  public static final String PHONE = "+49 40 5551234";
  public static final String EMAIL = "kontakt@nordlicht.example";
  public static final String WEBSITE = "https://nordlicht.example";
  public static final String TAX_ID = "DE298765431";
  public static final String IBAN = "DE89370400440532013000";

  /** The sender address of the mail account: not the owner's e-mail. */
  public static final String SENDER = "rechnungen@versand-nordlicht.example";

  /** SMTP user and stored password of the mail account: secrets. */
  public static final String SMTP_USER = "smtp-login-nordlicht-55";

  public static final String SMTP_PASSWORD = "enc-Pw-Nordlicht-7f3a9c";

  /** Labels of the owner fields ({@link ProcedureText#label}). */
  public static final Pattern NAME =
      ProcedureText.label("inhaber(?:in)?|vor-?\\s*und\\s+nachname|name");

  public static final Pattern FIRST = ProcedureText.label("inhaber(?:in)?|vorname|name");
  public static final Pattern LAST = ProcedureText.label("inhaber(?:in)?|nachname|name");
  public static final Pattern FIRM = ProcedureText.label("firma|firmenname|unternehmen");
  public static final Pattern LEGAL_FORM = ProcedureText.label("rechtsform");
  public static final Pattern ADDRESS = ProcedureText.label("anschrift|adresse|straße");
  public static final Pattern PLACE = ProcedureText.label("anschrift|adresse|ort|plz");
  public static final Pattern TELEPHONE = ProcedureText.label("telefon");
  public static final Pattern MAIL = ProcedureText.label("e-?mail");
  public static final Pattern SITE = ProcedureText.label("website|webseite|internet\\w*");
  public static final Pattern TAX = ProcedureText.label("steuer\\w*|ust-?id\\w*|umsatzsteuer\\w*");
  public static final Pattern BANK = ProcedureText.label("iban|bankverbindung");

  /** The six numbered types in the order of {@link NumberSchemeService#schemes()}. */
  public static final Map<Integer, Pattern> TYPES = types();

  private ProcedureFixture() {}

  private static Map<Integer, Pattern> types() {
    Map<Integer, Pattern> types = new LinkedHashMap<>();
    types.put(1, ProcedureText.p("(?<!\\p{L})rechnung"));
    types.put(2, ProcedureText.p("angebot"));
    types.put(3, ProcedureText.p("kostenvoranschlag"));
    types.put(4, ProcedureText.p("abschlags|teilrechnung"));
    types.put(5, ProcedureText.p("schlussrechnung"));
    types.put(6, ProcedureText.p("storno"));
    return types;
  }

  /**
   * The owner with every field filled.
   *
   * @param smallBusiness § 19 UStG or not
   * @return a new owner (id 0)
   */
  public static Owner owner(boolean smallBusiness) {
    return owner(smallBusiness, PHONE, WEBSITE);
  }

  /**
   * The owner with the given optional contact fields.
   *
   * @param smallBusiness § 19 UStG or not
   * @param phone the phone ("" for none)
   * @param website the website ("" for none)
   * @return a new owner (id 0)
   */
  public static Owner owner(boolean smallBusiness, String phone, String website) {
    return new Owner(
        0,
        FIRST_NAME,
        LAST_NAME,
        COMPANY,
        COMPANY_TYPE,
        POSTAL_CODE,
        CITY,
        STREET,
        HOUSE_NUMBER,
        phone,
        EMAIL,
        website,
        TAX_ID,
        IBAN,
        smallBusiness);
  }

  /**
   * Replaces the stored owner (the table holds one owner per company: never a second save).
   *
   * @param owner the new values
   */
  public static void replaceOwner(Owner owner) {
    owner.setId(TestWiring.ownerRepository().findOwner().getId());
    TestWiring.ownerRepository().update(owner);
  }

  /**
   * Gives the six types different prefixes, patterns, counter modes and next counters.
   *
   * @return the schemes afterwards (expected values of the document)
   */
  public static List<NumberSchemeService.TypeScheme> numberSeries() {
    return TestWiring.numberSchemeService()
        .update(
            List.of(
                new SchemeChange(1, "NLR", "{präfix}-{jahr}-{nr:4}", true, 41),
                new SchemeChange(2, "NLA", "{präfix}_{nr:5}", false, 77),
                new SchemeChange(3, "NLK", "{präfix}-K{jahr}-{nr:3}", true, 12),
                new SchemeChange(4, "NLT", "{präfix}-T{nr:4}", false, 305),
                new SchemeChange(5, "NLS", "{präfix}-{jahr2}-{nr:2}", true, 9),
                new SchemeChange(6, "NLX", "{präfix}{jahr}_{nr:4}", false, 58)));
  }

  /** Stores the sender account, with SMTP user and password. */
  public static void mailAccount() {
    TestWiring.mailAccountRepository()
        .insert(
            new MailAccount(
                0,
                "Versandkonto Nordlicht",
                "smtp.versand-nordlicht.example",
                587,
                "STARTTLS",
                SMTP_USER,
                SMTP_PASSWORD,
                SENDER,
                "Nordlicht Rechnungen",
                true));
  }

  /**
   * The secrets of the stored company data as named checks.
   *
   * @return check id to value
   */
  public static Map<String, String> secrets() {
    Map<String, String> secrets = new LinkedHashMap<>();
    secrets.put("smtp-benutzer", SMTP_USER);
    secrets.put("smtp-passwort", SMTP_PASSWORD);
    return secrets;
  }
}
