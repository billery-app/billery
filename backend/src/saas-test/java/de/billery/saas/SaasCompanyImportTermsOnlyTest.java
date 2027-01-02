package de.billery.saas;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Only terms configured, no AV-Vertrag: the import needs the terms alone (#172). */
class SaasCompanyImportTermsOnlyTest extends SaasCompanyImportLegalBase {

  @DynamicPropertySource
  static void legal(DynamicPropertyRegistry registry) {
    registry.add("billery.legal.terms-url", () -> "https://billery.example.com/agb");
    registry.add("billery.legal.terms-version", () -> "2027-01");
  }

  @Test
  void anImportIntoANewCompanyNeedsOnlyTheTerms172() throws Exception {
    importNeedsTheCurrentVersions("2027-01", null, "terms=2027-01");
  }
}
