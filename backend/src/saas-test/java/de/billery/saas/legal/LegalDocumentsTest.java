package de.billery.saas.legal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link LegalDocuments} (#36): links, versions and what has to be accepted. */
class LegalDocumentsTest {

  private static final String AGB = "https://billery.example.com/agb";
  private static final String AVV = "https://billery.example.com/avv";

  @Test
  void withoutDocumentsNothingIsRequired() {
    LegalDocuments none = LegalDocuments.none();
    assertFalse(none.acceptanceRequired());
    assertEquals("", none.versionsKey());
    assertTrue(none.matches(null, null));
    assertEquals("", none.mailFooter());
  }

  @Test
  void termsAndAvvAreAcceptedInTheirCurrentVersions() {
    LegalDocuments legal = new LegalDocuments("", "", AGB, "2027-01", AVV, "1.1");
    assertTrue(legal.acceptanceRequired());
    assertEquals("terms=2027-01;dpa=1.1", legal.versionsKey());
    assertTrue(legal.matches("2027-01", "1.1"));
    assertFalse(legal.matches("2026-12", "1.1"), "an old version is not the current one");
    assertFalse(legal.matches("2027-01", null));
    assertFalse(legal.matches(null, null));
  }

  @Test
  void onlyOneDocumentIsFine() {
    LegalDocuments avvOnly = new LegalDocuments("", "", "", "", AVV, "1.0");
    assertEquals("dpa=1.0", avvOnly.versionsKey());
    assertTrue(avvOnly.matches(null, "1.0"));
  }

  @Test
  void onlyHttpsAddressesAreLinked() {
    for (String bad :
        new String[] {
          "javascript:alert(1)",
          "http://billery.example.com/i",
          "/impressum",
          "https:///x",
          "https://user:geheim@billery.example.com/impressum",
          "kein url"
        }) {
      LegalDocuments legal = new LegalDocuments(bad, bad, "", "", "", "");
      assertEquals("", legal.forApp().get("imprintUrl"), bad);
      assertEquals("", legal.forApp().get("privacyUrl"), bad);
    }
    LegalDocuments good =
        new LegalDocuments(" https://billery.example.com/impressum ", "", "", "", "", "");
    assertEquals("https://billery.example.com/impressum", good.forApp().get("imprintUrl"));
  }

  @Test
  void aContractThatCannotBeRecordedStopsTheStart() {
    assertThrows(IllegalStateException.class, () -> new LegalDocuments("", "", AGB, "", "", ""));
    assertThrows(IllegalStateException.class, () -> new LegalDocuments("", "", "", "1.0", "", ""));
    assertThrows(
        IllegalStateException.class,
        () -> new LegalDocuments("", "", "http://billery.example.com/agb", "1.0", "", ""));
    assertThrows(
        IllegalStateException.class,
        () -> new LegalDocuments("", "", AGB, "Fassung vom 1.1.;DROP", "", ""));
  }

  @Test
  void systemMailsEndWithImprintAndPrivacy() {
    LegalDocuments legal =
        new LegalDocuments(
            "https://billery.example.com/impressum",
            "https://billery.example.com/datenschutz",
            "",
            "",
            "",
            "");
    assertEquals(
        "\n-- \nImpressum: https://billery.example.com/impressum\n"
            + "Datenschutz: https://billery.example.com/datenschutz\n",
        legal.mailFooter());
  }
}
