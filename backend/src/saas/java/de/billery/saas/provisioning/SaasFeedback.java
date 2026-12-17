package de.billery.saas.provisioning;

import de.billery.config.AppVersion;
import de.billery.saas.tenant.TenantContext;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Immediate delivery of feedback from a member of an active company. No feedback history or retry
 * queue. Only quota reservations survive the request, including failed delivery attempts.
 */
@Service
@Profile("saas")
public class SaasFeedback {
  private static final String QUOTA = "feedback";
  private final DailyQuota quota;
  private final JdbcClient jdbc;
  private final AppVersion version;
  private final SaasFeedbackSender sender;

  /** Prevent ntfy from turning a large notification into a file attachment. */
  private static final int MAX_NOTIFICATION_BYTES = 4096;

  /** Result of one attempt, without details of the destination or the reached limit. */
  public enum Outcome {
    SENT,
    DISABLED,
    INVALID,
    LIMITED,
    REFUSED,
    UNAVAILABLE
  }

  /** Only form data can be supplied by a caller. Identity comes from the authenticated request. */
  public record Message(String message, String category, String language, boolean reply) {}

  /** Registers both refusal counters, including when feedback is switched off. */
  public SaasFeedback(
      DailyQuota quota, JdbcClient jdbc, AppVersion version, SaasFeedbackSender sender) {
    this.quota = quota;
    this.jdbc = jdbc;
    this.version = version;
    this.sender = sender;
    quota.declare(QUOTA, "user", "tenant");
  }

  /** The form is hidden for a closed or suspended tenant, even though GET remains allowed. */
  public boolean enabled() {
    return sender.enabled() && company(Permissions.tenant()).isPresent();
  }

  private Optional<String> company(int tenant) {
    return jdbc.sql("SELECT name FROM tenant WHERE id = :id AND status = 'ACTIVE'")
        .param("id", tenant)
        .query(String.class)
        .optional();
  }

  /** Reserve both limits atomically and release the quota lock before contacting ntfy. */
  public Outcome send(Message message) {
    int tenant = Permissions.tenant();
    String user = Permissions.user().toString();
    Optional<String> company = company(tenant);
    if (!sender.enabled() || company.isEmpty()) {
      return Outcome.DISABLED;
    }
    String body =
        "Account: "
            + user
            + "\nCompany: "
            + tenant
            + " · "
            + singleLine(company.get())
            + (message.reply() ? "\nReply: " + singleLine(TenantContext.userEmail()) : "")
            + "\n/settings/help · "
            + message.language()
            + " · Billery "
            + version.version()
            + (message.category().isEmpty() ? "" : "\nCategory: " + message.category())
            + "\n\n"
            + message.message();
    if (body.getBytes(StandardCharsets.UTF_8).length > MAX_NOTIFICATION_BYTES) {
      return Outcome.INVALID;
    }
    if (quota
        .claimRolling(
            QUOTA,
            List.of(
                new DailyQuota.Limit("user", user, 5),
                new DailyQuota.Limit("tenant", Integer.toString(tenant), 20)))
        .isPresent()) {
      return Outcome.LIMITED;
    }
    return sender.publish(body);
  }

  /** Keep account fields on distinct lines, ahead of the member's free text. */
  private static String singleLine(String value) {
    return value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
  }
}
