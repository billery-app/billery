package de.billery.saas.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Profile;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * ZITADEL v2 adapter for closed registration. An active user can still lack a first sign-in method,
 * for example when creating the user succeeded but requesting an invite code failed. Each new
 * invitation checks that state again. Billery stores no provider user id or code.
 */
@Service
@Profile("saas")
@Conditional(ZitadelAccounts.Configured.class)
public final class ZitadelAccounts implements InvitationAccounts {

  private static final Logger LOG = LoggerFactory.getLogger(ZitadelAccounts.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Duration TIMEOUT = Duration.ofSeconds(10);
  private static final Set<String> SIGN_IN_METHODS =
      Set.of(
          "AUTHENTICATION_METHOD_TYPE_PASSWORD",
          "AUTHENTICATION_METHOD_TYPE_PASSKEY",
          "AUTHENTICATION_METHOD_TYPE_IDP");

  private final URI base;
  private final String token;
  private final String organization;
  private final HttpClient client;

  /** Compose also passes empty variables. Only a nonblank token enables this adapter. */
  static final class Configured implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      return StringUtils.hasText(context.getEnvironment().getProperty("billery.zitadel.token"));
    }
  }

  /**
   * @param url optional API base overriding the sign-in issuer
   * @param issuer the effective issuer used by the app
   * @param token the service user's personal access token
   * @param organization the organization managing the invited users
   */
  @Autowired
  public ZitadelAccounts(
      @Value("${billery.zitadel.url:}") String url,
      SignInIssuer issuer,
      @Value("${billery.zitadel.token}") String token,
      @Value("${billery.zitadel.organization-id:}") String organization) {
    this(
        apiBase(url, issuer),
        token,
        organization,
        HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
  }

  /** Resolve the API base only for an enabled adapter, preserving any path prefix. */
  static URI apiBase(String url, SignInIssuer issuer) {
    String address = url.isBlank() ? issuer.value() : url.trim();
    URI uri = URI.create(address.replaceAll("/+$", "") + "/");
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getHost() == null
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null) {
      throw new IllegalStateException(
          "BILLERY_ZITADEL_URL or the sign-in issuer must be an HTTPS address");
    }
    return uri;
  }

  /** The test client talks to a local HTTP stand-in. */
  ZitadelAccounts(URI base, String token, String organization, HttpClient client) {
    if (organization.isBlank()) {
      throw new IllegalStateException(
          "BILLERY_ZITADEL_TOKEN needs BILLERY_ZITADEL_ORGANIZATION_ID");
    }
    this.base = base;
    this.token = token.trim();
    this.organization = organization.trim();
    this.client = client;
  }

  @Override
  public Result prepare(String email) {
    try {
      Optional<JsonNode> user = find(email);
      if (user.isPresent()) {
        return prepareExisting(user.get());
      }
      String id;
      try {
        id = create(email);
      } catch (ProviderRefused e) {
        if (e.status != 409) {
          throw e;
        }
        // A concurrent create can win. A username conflict alone proves nothing about sign-in.
        return prepareExisting(find(email).orElseThrow(() -> e));
      }
      return invite(id);
    } catch (IOException e) {
      LOG.warn("ZITADEL could not prepare an invited account: {}", e.getMessage());
      return Result.FAILED;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Result.FAILED;
    }
  }

  /** Never issue a new code for a disabled account or replace an established sign-in. */
  private Result prepareExisting(JsonNode user) throws IOException, InterruptedException {
    String state = user.path("state").asText();
    return switch (state) {
      case "USER_STATE_INACTIVE", "USER_STATE_LOCKED" -> Result.UNAVAILABLE;
      case "USER_STATE_INITIAL", "USER_STATE_ACTIVE" -> {
        String id = userId(user);
        yield hasSignIn(id) ? Result.READY : invite(id);
      }
      default -> throw new IOException("Unexpected ZITADEL user state");
    };
  }

  /** Query all domains for a primary sign-in method. Second factors alone do not enable sign-in. */
  private boolean hasSignIn(String id) throws IOException, InterruptedException {
    JsonNode response = call("v2/users/" + id + "/authentication_methods", null);
    JsonNode methods = response.path("authMethodTypes");
    // Protobuf JSON may omit an empty repeated field.
    if (methods.isMissingNode() && response.path("details").isObject()) {
      return false;
    }
    if (!methods.isArray()) {
      throw new IOException("Missing authentication methods in ZITADEL response");
    }
    for (JsonNode method : methods) {
      if (SIGN_IN_METHODS.contains(method.asText())) {
        return true;
      }
    }
    return false;
  }

  /** Only a single matching account in the configured organization can be provisioned. */
  private Optional<JsonNode> find(String email) throws IOException, InterruptedException {
    ObjectNode body = JSON.createObjectNode();
    body.putObject("query").put("limit", 2);
    ArrayNode queries = body.putArray("queries");
    ObjectNode query = queries.addObject().putObject("emailQuery");
    query.put("emailAddress", email);
    query.put("method", "TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE");
    queries.addObject().putObject("organizationIdQuery").put("organizationId", organization);
    JsonNode response = call("v2/users", body);
    JsonNode result = response.path("result");
    if (result.isMissingNode() && response.path("details").isObject()) {
      return Optional.empty();
    }
    if (!result.isArray() || result.size() > 1) {
      throw new IOException("Invalid or ambiguous ZITADEL user search result");
    }
    return Optional.ofNullable(result.get(0));
  }

  /** Suppress the separate address-verification mail. Setup through the invite verifies it. */
  private String create(String email) throws IOException, InterruptedException {
    String local = email.substring(0, email.indexOf('@'));
    String name = local.substring(0, Math.min(200, local.length()));
    ObjectNode body = JSON.createObjectNode();
    body.putObject("organization").put("orgId", organization);
    body.putObject("profile").put("givenName", name).put("familyName", name);
    ObjectNode address = body.putObject("email");
    address.put("email", email);
    address.putObject("returnCode");
    return userId(call("v2/users/human", body));
  }

  private static String userId(JsonNode user) throws IOException {
    String id = user.path("userId").asText("");
    if (id.isBlank()) {
      throw new IOException("Missing userId in ZITADEL response");
    }
    return id;
  }

  private Result invite(String id) throws IOException, InterruptedException {
    ObjectNode body = JSON.createObjectNode();
    body.putObject("sendCode").put("applicationName", "Billery");
    call("v2/users/" + id + "/invite_code", body);
    return Result.INVITED;
  }

  /** GET for method lookup, POST for requests with a JSON body. */
  private JsonNode call(String path, ObjectNode body) throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(base.resolve(path))
            .timeout(TIMEOUT)
            .header("Authorization", "Bearer " + token)
            .header("Accept", "application/json");
    if (body != null) {
      request
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    }
    HttpResponse<String> response =
        client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() / 100 != 2) {
      // Keep the status even for a non-JSON conflict. Provider messages may include personal data.
      throw new ProviderRefused(response.statusCode(), path);
    }
    return JSON.readTree(response.body());
  }

  /** Only a conflict from user creation is recoverable by a second lookup. */
  private static final class ProviderRefused extends IOException {
    private static final long serialVersionUID = 1L;
    private final int status;

    ProviderRefused(int status, String path) {
      super("/" + path.replaceAll("users/[^/]+/", "users/<id>/") + " answered " + status);
      this.status = status;
    }
  }
}
