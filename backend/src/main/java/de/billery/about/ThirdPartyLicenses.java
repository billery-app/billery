package de.billery.about;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The third-party components of the backend and their licences (#18, Einstellungen → App & Hilfe →
 * Hilfe → "Über diese Version"), read from the CycloneDX SBOM that the build puts into the JAR
 * ({@code META-INF/sbom/application.cdx.json}, {@code cyclonedx-maven-plugin} as configured by the
 * Spring Boot parent). A build without it (an offline Maven build, the IDE) lists nothing rather
 * than failing.
 */
public final class ThirdPartyLicenses {

  /** Where the build puts the SBOM on the classpath. */
  public static final String SBOM = "META-INF/sbom/application.cdx.json";

  private static final Logger LOG = Logger.getLogger(ThirdPartyLicenses.class.getName());

  private ThirdPartyLicenses() {}

  /**
   * One component: its Maven coordinates without the version, the version and the licences as the
   * SBOM names them (an SPDX id, a licence name or an SPDX expression).
   *
   * @param name {@code group:artifact}
   * @param version the version shipped
   * @param licenses the licences, empty when the component declares none
   */
  public record Component(String name, String version, List<String> licenses) {}

  /**
   * Reads the SBOM of this build from the classpath.
   *
   * @return the components sorted by name, empty without an SBOM
   */
  public static List<Component> ofThisBuild() {
    try (InputStream sbom =
        Thread.currentThread().getContextClassLoader().getResourceAsStream(SBOM)) {
      if (sbom == null) {
        LOG.info("No SBOM in this build (" + SBOM + "): the licence list stays empty");
        return List.of();
      }
      return read(sbom);
    } catch (IOException e) {
      LOG.log(Level.WARNING, "The SBOM of this build could not be read", e);
      return List.of();
    }
  }

  /**
   * Reads the components of a CycloneDX JSON document.
   *
   * @param sbom the document
   * @return the components sorted by name
   * @throws IOException when the document is not JSON
   */
  public static List<Component> read(InputStream sbom) throws IOException {
    JsonNode components = new ObjectMapper().readTree(sbom).path("components");
    List<Component> list = new ArrayList<>();
    for (JsonNode component : components) {
      String group = component.path("group").asText("");
      String name = component.path("name").asText("");
      list.add(
          new Component(
              group.isEmpty() ? name : group + ":" + name,
              component.path("version").asText(""),
              licenses(component.path("licenses"))));
    }
    list.sort(Comparator.comparing(Component::name).thenComparing(Component::version));
    return List.copyOf(list);
  }

  private static List<String> licenses(JsonNode entries) {
    List<String> licenses = new ArrayList<>();
    for (JsonNode entry : entries) {
      JsonNode license = entry.path("license");
      String text =
          firstNonEmpty(
              license.path("id").asText(""),
              license.path("name").asText(""),
              entry.path("expression").asText(""));
      if (!text.isEmpty()) {
        licenses.add(text);
      }
    }
    return List.copyOf(licenses);
  }

  private static String firstNonEmpty(String... values) {
    for (String value : values) {
      if (!value.isEmpty()) {
        return value;
      }
    }
    return "";
  }
}
