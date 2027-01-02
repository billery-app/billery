package de.billery.saas;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Only an AV-Vertrag configured, no terms: the import needs the AV-Vertrag alone (#172). */
class SaasCompanyImportDpaOnlyTest extends SaasCompanyImportLegalBase {

  @DynamicPropertySource
  static void legal(DynamicPropertyRegistry registry) {
    registry.add("billery.legal.dpa-url", () -> "https://billery.example.com/avv");
    registry.add("billery.legal.dpa-version", () -> "1.1");
  }

  @Test
  void anImportIntoANewCompanyNeedsOnlyTheDpa172() throws Exception {
    importNeedsTheCurrentVersions(null, "1.1", "dpa=1.1");
  }
}
