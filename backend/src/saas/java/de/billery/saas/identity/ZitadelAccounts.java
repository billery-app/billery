package de.billery.saas.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Gives an invited address a sign-in at ZITADEL when the provider's own registration is off (closed
 * beta): an address without an account gets a new user in the operator's organization, and ZITADEL
 * mails it an invitation to set up its sign-in, which also verifies the address. An account that
 * has not been set up yet gets a fresh invitation; an account in use is left alone.
 *
 * <p>Switched on by {@code BILLERY_ZITADEL_TOKEN} (a personal access token of a service user that
 * may manage the organization's users) together with {@code BILLERY_ZITADEL_ORGANIZATION_ID};
 * {@code BILLERY_ZITADEL_URL} defaults to {@code BILLERY_OIDC_ISSUER}. Nothing here decides who may
 * join a company: that is still the invitation, accepted with the verified address.
 */
@Service
@Profile("saas")
public class ZitadelAccounts {

  private static final Logger LOG = LoggerFactory.getLogger(ZitadelAccounts.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  /** What happened to the invited address at the provider. */
  public enum Result {
    /** No provider is configured: the person needs an account some other way. */
    OFF,
    /** The address already has an account in use: it signs in as usual. */
    EXISTING,
    /** The provider mails the person an invitation to set up the sign-in. */
    INVITED,
    /** The provider could not be reached or refused (logged without the address). */
    FAILED
  }

  private final URI base;
  private final String token;
  private final String organization;
  private final HttpClient client;

  /**
   * @param url the provider's address ({@code BILLERY_ZITADEL_URL}); empty: the sign-in issuer
   * @param issuer the issuer the app signs in at ({@code BILLERY_OIDC_ISSUER})
   * @param token the service user's personal access token; empty switches this off
   * @param organization the organization new users are created in
   * @throws IllegalStateException if a token is set without an organization or an https address
   */
  @Autowired
  public ZitadelAccounts(
      @Value("${billery.zitadel.url:}") String url,
      @Value("${billery.oidc.issuer:}") String issuer,
      @Value("${billery.zitadel.token:}") String token,
      @Value("${billery.zitadel.organization-id:}") String organization) {
    this(
        url == null || url.isBlank() ? issuer : url,
        token,
        organization,
        HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
  }

  ZitadelAccounts(String url, String token, String organization, HttpClient client) {
    this.token = token == null ? "" : token.trim();
    this.organization = organization == null ? "" : organization.trim();
    this.client = client;
    if (this.token.isEmpty()) {
      this.base = null;
      return;
    }
    if (this.organization.isEmpty()) {
      throw new IllegalStateException(
          "BILLERY_ZITADEL_TOKEN needs BILLERY_ZITADEL_ORGANIZATION_ID, the organization new"
              + " users are created in");
    }
    String address = url == null ? "" : url.trim().replaceAll("/+$", "");
    if (!address.startsWith("https://") && !address.startsWith("http://127.0.0.1:")) {
      throw new IllegalStateException(
          "BILLERY_ZITADEL_URL (or BILLERY_OIDC_ISSUER) must be the provider's https address,"
              + " not '"
              + address
              + "'");
    }
    this.base = URI.create(address + "/");
  }

  /**
   * Whether invited addresses get an account at the provider.
   *
   * @return false without a token
   */
  public boolean enabled() {
    return base != null;
  }

  /**
   * Makes sure an invited address can sign in: creates the user and has the provider invite it,
   * invites again a user who has not set up a sign-in yet, or leaves an account in use alone.
   *
   * @param email the invited address, lower case
   * @return what happened; never throws for a provider problem
   */
  public Result prepare(String email) {
    if (!enabled()) {
      return Result.OFF;
    }
    try {
      JsonNode user = find(email);
      String id;
      if (user == null) {
        id = create(email);
        if (id == null) {
          return Result.EXISTING;
        }
      } else if ("USER_STATE_INITIAL".equals(user.path("state").asText())) {
        id = user.path("userId").asText();
      } else {
        return Result.EXISTING;
      }
      call("v2/users/" + id + "/invite_code", inviteBody());
      return Result.INVITED;
    } catch (IOException e) {
      LOG.warn("ZITADEL could not set up an invited account: {}", e.getMessage());
      return Result.FAILED;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Result.FAILED;
    }
  }

  /** The user with this address, or null; the address is unique for sign-in, so one at most. */
  private JsonNode find(String email) throws IOException, InterruptedException {
    ObjectNode body = JSON.createObjectNode();
    body.putObject("query").put("limit", 1);
    ObjectNode query = body.putArray("queries").addObject().putObject("emailQuery");
    query.put("emailAddress", email);
    query.put("method", "TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE");
    JsonNode result = call("v2/users", body).path("result");
    return result.isArray() && !result.isEmpty() ? result.get(0) : null;
  }

  /**
   * Creates a human user without a sign-in. The name is the address's local part (ZITADEL needs
   * one; the person can change it); the address is verified by the invitation, so ZITADEL's own
   * verification mail is suppressed ({@code returnCode}). Null when ZITADEL already has the address
   * (409, e.g. in an organization the token cannot search): that person can sign in already.
   */
  private String create(String email) throws IOException, InterruptedException {
    String local = email.substring(0, email.indexOf('@'));
    String name = local.length() > 200 ? local.substring(0, 200) : local;
    ObjectNode body = JSON.createObjectNode();
    body.putObject("organization").put("orgId", organization);
    body.putObject("profile").put("givenName", name).put("familyName", name);
    ObjectNode address = body.putObject("email");
    address.put("email", email);
    address.putObject("returnCode");
    String id;
    try {
      id = call("v2/users/human", body).path("userId").asText();
    } catch (ProviderRefused e) {
      if (e.status == 409) {
        return null;
      }
      throw e;
    }
    if (id.isEmpty()) {
      throw new ProviderRefused(200, "no userId in the answer to creating a user");
    }
    return id;
  }

  private static ObjectNode inviteBody() {
    ObjectNode body = JSON.createObjectNode();
    body.putObject("sendCode").put("applicationName", "Billery");
    return body;
  }

  private JsonNode call(String path, ObjectNode body) throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder(base.resolve(path))
            .timeout(TIMEOUT)
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
            .build();
    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() / 100 != 2) {
      // the answer names the problem (missing permission, invalid argument), not the address
      throw new ProviderRefused(
          response.statusCode(),
          "POST /"
              + path.replaceAll("users/[^/]+/", "users/<id>/")
              + " answered "
              + response.statusCode()
              + " "
              + JSON.readTree(response.body().isEmpty() ? "{}" : response.body())
                  .path("message")
                  .asText()
                  .replaceAll("[^\\s]+@[^\\s]+", "<address>"));
    }
    return JSON.readTree(response.body());
  }

  /** The provider answered with an error status (an {@link IOException}, like no answer at all). */
  private static final class ProviderRefused extends IOException {
    private static final long serialVersionUID = 1L;

    /** The HTTP status of the answer. */
    private final int status;

    ProviderRefused(int status, String message) {
      super(message);
      this.status = status;
    }
  }
}
