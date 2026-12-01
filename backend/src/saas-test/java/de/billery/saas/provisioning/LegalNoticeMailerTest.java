package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.mail.MailMessage;
import de.billery.saas.legal.LegalDocuments;
import org.junit.jupiter.api.Test;

/** {@link LegalNoticeMailer#compose}: the notice about new terms (#36). */
class LegalNoticeMailerTest {

  @Test
  void namesTheCompanyTheNewVersionsAndWhatToDo() {
    LegalDocuments legal =
        new LegalDocuments(
            "https://billery.example.com/impressum",
            "",
            "https://billery.example.com/agb",
            "2027-01",
            "https://billery.example.com/avv",
            "1.1");
    MailMessage mail =
        LegalNoticeMailer.compose(
            new LegalNoticeMailer.Recipient(7, "Muster\nDesign", "owner@example.com"),
            legal,
            "https://app.example.com");
    assertEquals("owner@example.com", mail.getTo());
    assertEquals("Neue Vertragsunterlagen für „Muster Design“ in Billery", mail.getSubject());
    assertEquals(
        "Hallo,\n\nfür Ihr Unternehmen „Muster Design“ in Billery gilt eine neue Fassung der"
            + " Vertragsunterlagen:\n\n"
            + "- AGB, Fassung 2027-01: https://billery.example.com/agb\n"
            + "- AV-Vertrag, Fassung 1.1: https://billery.example.com/avv\n"
            + "\nBitte melden Sie sich an (https://app.example.com) und stimmen Sie der neuen"
            + " Fassung zu; Billery zeigt Ihnen dafür einen Hinweis. Bis dahin können Sie wie"
            + " gewohnt weiterarbeiten.\n"
            + "\n-- \nImpressum: https://billery.example.com/impressum\n",
        mail.getText());
  }
}
