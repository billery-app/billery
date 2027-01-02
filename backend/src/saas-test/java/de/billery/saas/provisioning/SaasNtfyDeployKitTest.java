package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The SaaS deploy kit ships an optional, self-hosted ntfy for the SaaS feedback: profile {@code
 * ntfy}, deny-all by default, reachable on the host only through loopback, never through Caddy.
 */
class SaasNtfyDeployKitTest {
  private static final Path KIT = Path.of("../deploy/saas");
  private static final Pattern PINNED =
      Pattern.compile("binwiederhier/ntfy:v?\\d+\\.\\d+\\.\\d+(@sha256:[0-9a-f]{64})?");
  private static final Pattern UPSTREAM =
      Pattern.compile("(?i)upstream[-_]base[-_]url[\"']?\\s*[:=]\\s*[\"']?https?://");

  private static Map<?, ?> services() throws IOException {
    Map<String, Object> compose =
        new Yaml(new SafeConstructor(new LoaderOptions()))
            .load(Files.readString(KIT.resolve("docker-compose.yml")));
    return assertInstanceOf(Map.class, compose.get("services"));
  }

  /** The ntfy service; the assertion names what is missing before anything else is read. */
  private static Map<?, ?> ntfy() throws IOException {
    Object service = services().get("ntfy");
    assertNotNull(service, "services.ntfy in deploy/saas/docker-compose.yml");
    return assertInstanceOf(Map.class, service);
  }

  /** The service definition plus every kit file it mounts from the repository. */
  private static String configuration(Map<?, ?> service) throws IOException {
    StringBuilder text = new StringBuilder(service.toString());
    Object volumes = service.get("volumes");
    if (volumes instanceof List<?> list) {
      for (Object volume : list) {
        String source = volume.toString().split(":")[0];
        if (source.startsWith("./")) {
          Path path = KIT.resolve(source.substring(2));
          if (Files.isDirectory(path)) {
            try (Stream<Path> files = Files.walk(path)) {
              for (Path file : files.filter(Files::isRegularFile).toList()) {
                text.append('\n').append(Files.readString(file));
              }
            }
          } else if (Files.isRegularFile(path)) {
            text.append('\n').append(Files.readString(path));
          }
        }
      }
    }
    return text.toString();
  }

  @Test
  void ntfyIsAnOptionalProfileWithAPinnedImage() throws IOException {
    Map<?, ?> service = ntfy();
    assertEquals(List.of("ntfy"), service.get("profiles"), "profiles");
    String image = String.valueOf(service.get("image"));
    assertTrue(PINNED.matcher(image).matches(), "pinned ntfy image, got " + image);
    assertFalse(service.toString().contains(":?"), "no required variable in an optional profile");
    for (Object other : services().keySet()) {
      if (!"ntfy".equals(other)) {
        Map<?, ?> definition = assertInstanceOf(Map.class, services().get(other));
        assertFalse(
            String.valueOf(definition.get("depends_on")).contains("ntfy"),
            other + " must start without the ntfy profile");
      }
    }
  }

  @Test
  void ntfyIsHardenedLikeTheOtherServices() throws IOException {
    Map<?, ?> service = ntfy();
    assertTrue(
        String.valueOf(service.get("security_opt")).contains("no-new-privileges:true"),
        "security_opt");
    assertEquals(Boolean.TRUE, service.get("read_only"), "read_only");
    assertEquals(List.of("ALL"), service.get("cap_drop"), "cap_drop");
    assertNotNull(service.get("mem_limit"), "mem_limit");
    assertNotNull(service.get("pids_limit"), "pids_limit");
    assertNotNull(service.get("logging"), "logging");
    assertNotNull(service.get("healthcheck"), "healthcheck");
    assertTrue(
        String.valueOf(service.get("networks")).contains("billery-network"), "billery-network");
    List<String> named = new ArrayList<>();
    for (Object volume : (List<?>) Objects.requireNonNullElse(service.get("volumes"), List.of())) {
      String source = volume.toString().split(":")[0];
      if (!source.startsWith(".") && !source.startsWith("/")) {
        named.add(source);
      }
    }
    assertFalse(named.isEmpty(), "a named volume for the auth database and the cache");
  }

  @Test
  void ntfyDeniesByDefaultAndStaysOnLoopback() throws IOException {
    Map<?, ?> service = ntfy();
    assertEquals(
        List.of("127.0.0.1:${NTFY_PORT:-2586}"),
        ((List<?>) Objects.requireNonNullElse(service.get("ports"), List.of()))
            .stream().map(p -> p.toString().substring(0, p.toString().lastIndexOf(':'))).toList(),
        "ntfy is published on host loopback only");
    String configuration = configuration(service);
    assertTrue(configuration.contains("deny-all"), "auth-default-access: deny-all");
    assertTrue(
        configuration.contains("cache-duration") || configuration.contains("CACHE_DURATION"),
        "a bounded message cache");
    assertFalse(UPSTREAM.matcher(configuration).find(), "upstream-base-url is off by default");
    assertFalse(
        Files.readString(KIT.resolve("Caddyfile")).toLowerCase().contains("ntfy"),
        "no Caddy route to ntfy");
  }

  @Test
  void theSelfHostedNtfyIsDocumented() throws IOException {
    String deployment = Files.readString(Path.of("../docs/operations/saas-deployment.md"));
    for (String fact : List.of("--profile ntfy", "deny-all", "upstream-base-url", "SSH", "iOS")) {
      assertTrue(deployment.contains(fact), "saas-deployment.md: " + fact);
    }
    assertTrue(
        Files.readString(Path.of("../deploy/saas/.env.example")).contains("NTFY_PORT"),
        "deploy/saas/.env.example: NTFY_PORT");
    for (String doc : List.of("saas-data-lifecycle.md", "saas-incident-response.md")) {
      String text = Files.readString(Path.of("../docs/operations", doc));
      assertTrue(text.contains("cache-duration"), doc + ": retention of the ntfy cache");
    }
  }
}
