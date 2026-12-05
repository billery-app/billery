package de.billery.about;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Reading the licences of the backend's components from a CycloneDX SBOM (#18). */
class ThirdPartyLicensesTest {

  private static InputStream json(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void readsIdsNamesAndExpressionsSortedByName() throws IOException {
    String sbom =
        """
        {"bomFormat": "CycloneDX", "components": [
          {"group": "org.example", "name": "zeta", "version": "2.0",
           "licenses": [{"license": {"id": "Apache-2.0"}}, {"license": {"id": "MIT"}}]},
          {"group": "org.bouncycastle", "name": "bcprov", "version": "1.87",
           "licenses": [{"license": {"name": "Bouncy Castle Licence", "url": "https://x"}}]},
          {"name": "serializer", "version": "2.7"},
          {"group": "org.example", "name": "alpha", "version": "1.0",
           "licenses": [{"expression": "EPL-2.0 OR GPL-2.0-with-classpath-exception"}]}
        ]}
        """;
    assertEquals(
        List.of(
            new ThirdPartyLicenses.Component(
                "org.bouncycastle:bcprov", "1.87", List.of("Bouncy Castle Licence")),
            new ThirdPartyLicenses.Component(
                "org.example:alpha", "1.0", List.of("EPL-2.0 OR GPL-2.0-with-classpath-exception")),
            new ThirdPartyLicenses.Component(
                "org.example:zeta", "2.0", List.of("Apache-2.0", "MIT")),
            new ThirdPartyLicenses.Component("serializer", "2.7", List.of())),
        ThirdPartyLicenses.read(json(sbom)));
  }

  @Test
  void aDocumentWithoutComponentsListsNothingAndNonJsonFails() throws IOException {
    assertTrue(ThirdPartyLicenses.read(json("{\"bomFormat\": \"CycloneDX\"}")).isEmpty());
    assertThrows(IOException.class, () -> ThirdPartyLicenses.read(json("kein json {")));
  }

  @Test
  void theBuildsOwnSbomIsReadWhenTheBuildMadeOne() {
    // the online Maven build writes it (CI, releases); an offline build has none and lists nothing
    List<ThirdPartyLicenses.Component> components = ThirdPartyLicenses.ofThisBuild();
    if (Thread.currentThread().getContextClassLoader().getResource(ThirdPartyLicenses.SBOM)
        != null) {
      assertTrue(
          components.stream().anyMatch(c -> c.name().equals("org.springframework:spring-core")),
          "Spring itself is a component of the build");
    } else {
      assertTrue(components.isEmpty());
    }
  }
}
