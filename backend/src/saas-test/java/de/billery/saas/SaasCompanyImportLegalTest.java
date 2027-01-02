package de.billery.saas;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Terms and AV-Vertrag configured: the import into a new company needs both (#172). */
class SaasCompanyImportLegalTest extends SaasCompanyImportLegalBase {

  @DynamicPropertySource
  static void legal(DynamicPropertyRegistry registry) {
    registry.add("billery.legal.terms-url", () -> "https://billery.example.com/agb");
    registry.add("billery.legal.terms-version", () -> "2027-01");
    registry.add("billery.legal.dpa-url", () -> "https://billery.example.com/avv");
    registry.add("billery.legal.dpa-version", () -> "1.1");
  }

  @Test
  void anImportIntoANewCompanyNeedsTermsAndDpa172() throws Exception {
    importNeedsTheCurrentVersions("2027-01", "1.1", "terms=2027-01;dpa=1.1");
  }
}
