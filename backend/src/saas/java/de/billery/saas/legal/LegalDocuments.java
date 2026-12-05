package de.billery.saas.legal;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * The operator's legal documents (#36), all configured in the {@code .env} of the SaaS kit; the
 * texts live on the operator's website, the app links them and records the acceptance.
 *
 * <ul>
 *   <li>Imprint and privacy policy ({@code BILLERY_LEGAL_IMPRINT_URL}, {@code
 *       BILLERY_LEGAL_PRIVACY_URL}): only linked.
 *   <li>Terms of service and the data processing agreement (AV-Vertrag): a URL and a version each
 *       ({@code BILLERY_LEGAL_TERMS_URL} / {@code _VERSION}, {@code BILLERY_LEGAL_DPA_URL} / {@code
 *       _VERSION}). When configured, creating a company requires accepting them in their current
 *       versions, and a new version asks the owners again ({@link LegalAcceptance}, {@link
 *       LegalNoticeMailer}).
 * </ul>
 *
 * <p>Only absolute {@code https} addresses with a host are used; a link that is anything else is
 * dropped with a warning, so a mistyped setting can never become a {@code javascript:} link. A
 * document with a URL but no version (or the other way round) stops the start: a contract whose
 * version cannot be recorded must not be offered.
 */
@Component
@Profile("saas")
public class LegalDocuments {

  /** A version: what the operator writes, e.g. {@code 2026-12} or {@code 1.1}. */
  private static final Pattern VERSION = Pattern.compile("[0-9A-Za-z][0-9A-Za-z._-]{0,39}");

  private static final Logger LOGGER = Logger.getLogger(LegalDocuments.class.getName());

  private final String imprintUrl;
  private final String privacyUrl;
  private final Document termsDocument;
  private final Document dpaDocument;

  /**
   * A document that is accepted: where it is and which version.
   *
   * @param url its address, empty when not configured
   * @param version its version, empty when not configured
   */
  public record Document(String url, String version) {
    /**
     * @return whether it is configured (and must be accepted)
     */
    public boolean configured() {
      return !url.isEmpty();
    }
  }

  /**
   * @param imprintUrl {@code BILLERY_LEGAL_IMPRINT_URL}
   * @param privacyUrl {@code BILLERY_LEGAL_PRIVACY_URL}
   * @param termsUrl {@code BILLERY_LEGAL_TERMS_URL}
   * @param termsVersion {@code BILLERY_LEGAL_TERMS_VERSION}
   * @param dpaUrl {@code BILLERY_LEGAL_DPA_URL}
   * @param dpaVersion {@code BILLERY_LEGAL_DPA_VERSION}
   * @throws IllegalStateException if a document has a URL without a valid version, or the other way
   *     round
   */
  public LegalDocuments(
      @Value("${billery.legal.imprint-url:}") String imprintUrl,
      @Value("${billery.legal.privacy-url:}") String privacyUrl,
      @Value("${billery.legal.terms-url:}") String termsUrl,
      @Value("${billery.legal.terms-version:}") String termsVersion,
      @Value("${billery.legal.dpa-url:}") String dpaUrl,
      @Value("${billery.legal.dpa-version:}") String dpaVersion) {
    this.imprintUrl = httpsOrEmpty("BILLERY_LEGAL_IMPRINT_URL", imprintUrl);
    this.privacyUrl = httpsOrEmpty("BILLERY_LEGAL_PRIVACY_URL", privacyUrl);
    this.termsDocument = document("BILLERY_LEGAL_TERMS", termsUrl, termsVersion);
    this.dpaDocument = document("BILLERY_LEGAL_DPA", dpaUrl, dpaVersion);
  }

  /** The documents of an installation without any (tests, development). */
  public static LegalDocuments none() {
    return new LegalDocuments("", "", "", "", "", "");
  }

  private static Document document(String name, String url, String version) {
    String link = url == null || url.isBlank() ? "" : httpsOrEmpty(name + "_URL", url);
    if (url != null && !url.isBlank() && link.isEmpty()) {
      throw new IllegalStateException(
          name + "_URL must be an https address, the document cannot be offered for acceptance");
    }
    String v = version == null ? "" : version.trim();
    if (link.isEmpty() != v.isEmpty()) {
      throw new IllegalStateException(
          name + "_URL and " + name + "_VERSION are set together or not at all");
    }
    if (!v.isEmpty() && !VERSION.matcher(v).matches()) {
      throw new IllegalStateException(
          name + "_VERSION may hold letters, digits, '.', '_' and '-' (at most 40): '" + v + "'");
    }
    return new Document(link, v);
  }

  /**
   * An absolute {@code https} address with a host, or the empty string.
   *
   * @param name the setting, for the warning
   * @param value the configured address
   * @return the address, or {@code ""} when it is missing or not {@code https}
   */
  static String httpsOrEmpty(String name, String value) {
    String trimmed = value == null ? "" : value.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    if (isHttpsWithHost(trimmed)) {
      return URI.create(trimmed).toString();
    }
    LOGGER.log(
        Level.WARNING,
        "{0} is not an https address and is not linked: {1}",
        new Object[] {name, trimmed});
    return "";
  }

  /** An https address with a host and without user information (the config is public). */
  private static boolean isHttpsWithHost(String value) {
    try {
      URI uri = new URI(value);
      return "https".equalsIgnoreCase(uri.getScheme())
          && uri.getHost() != null
          && uri.getRawUserInfo() == null;
    } catch (URISyntaxException e) {
      return false;
    }
  }

  /**
   * @return the terms of service
   */
  public Document terms() {
    return termsDocument;
  }

  /**
   * @return the data processing agreement (AV-Vertrag)
   */
  public Document dpa() {
    return dpaDocument;
  }

  /**
   * @return whether creating a company requires an acceptance (terms or AV-Vertrag configured)
   */
  public boolean acceptanceRequired() {
    return termsDocument.configured() || dpaDocument.configured();
  }

  /**
   * The versions to accept as one text, the way they are recorded in {@code tenant_audit} (and
   * compared): {@code terms=<version>;dpa=<version>}, the parts that are configured.
   *
   * @return the text, empty when nothing is to be accepted
   */
  public String versionsKey() {
    StringBuilder key = new StringBuilder();
    if (termsDocument.configured()) {
      key.append("terms=").append(termsDocument.version());
    }
    if (dpaDocument.configured()) {
      key.append(key.isEmpty() ? "" : ";").append("dpa=").append(dpaDocument.version());
    }
    return key.toString();
  }

  /**
   * Whether a request names exactly the configured versions.
   *
   * @param termsVersion the terms version the user accepted
   * @param dpaVersion the AV-Vertrag version the user accepted
   * @return true when every configured document is accepted in its current version
   */
  public boolean matches(String termsVersion, String dpaVersion) {
    return (!termsDocument.configured() || termsDocument.version().equals(termsVersion))
        && (!dpaDocument.configured() || dpaDocument.version().equals(dpaVersion));
  }

  /**
   * What {@code GET /api/config} tells the app (public: it is shown before a company exists).
   *
   * @return the links and versions, empty strings where nothing is configured
   */
  public Map<String, String> forApp() {
    Map<String, String> legal = new LinkedHashMap<>();
    legal.put("imprintUrl", imprintUrl);
    legal.put("privacyUrl", privacyUrl);
    legal.put("termsUrl", termsDocument.url());
    legal.put("termsVersion", termsDocument.version());
    legal.put("dpaUrl", dpaDocument.url());
    legal.put("dpaVersion", dpaDocument.version());
    return legal;
  }

  /**
   * The lines a system mail ends with (imprint and privacy policy), empty when none is set.
   *
   * @return the footer, starting with a separator, or {@code ""}
   */
  public String mailFooter() {
    StringBuilder footer = new StringBuilder();
    if (!imprintUrl.isEmpty()) {
      footer.append("Impressum: ").append(imprintUrl).append('\n');
    }
    if (!privacyUrl.isEmpty()) {
      footer.append("Datenschutz: ").append(privacyUrl).append('\n');
    }
    return footer.isEmpty() ? "" : "\n-- \n" + footer;
  }
}
