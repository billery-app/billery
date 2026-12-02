package de.billery.saas.provisioning;

import de.billery.data.Database;
import de.billery.mail.MailException;
import de.billery.mail.MailMessage;
import de.billery.mail.MailProvider;
import de.billery.saas.legal.LegalDocuments;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells the owners of every active company by mail when the operator published a new version of the
 * terms or the AV-Vertrag (#36), once per company and version. In the app the owner is then asked
 * to accept ({@link LegalAcceptance}); the mail is the notice, the acceptance the proof.
 *
 * <p>Runs two minutes after the start and then every hour. It has to see every company, which
 * row-level security never lets the application's login do, so it connects as the owner of the
 * tables ({@code DB_MIGRATION_USER}, {@link Database#migrationDataSource()}; row-level security is
 * not forced, so the owner sees every row). The application's role gets no access across tenants
 * for it; without a migration user of its own the job does not run. Per company, in one
 * transaction: a transaction-scoped advisory lock (several instances never send twice at the same
 * time), a fresh check, the mails to its owners through the operator's system account ({@code
 * MAIL_*}), then {@link TenantAuditLog#LEGAL_NOTIFIED} with the versions for that company. A failed
 * mail rolls the record back, so the company is tried again an hour later. Nothing happens without
 * configured documents or without a system mail account.
 *
 * <p>Delivery is at least once, on purpose: the mails go out before the record is written, so if
 * the record or the commit fails afterwards, the owners get the notice a second time an hour later.
 * Recording first would turn a failed mail into a notice that is never sent; for a notice about new
 * contract documents a rare duplicate is the better failure. The proof that matters is the
 * acceptance, not the mail.
 */
@Component
@Profile("saas")
public class LegalNoticeMailer {

  private static final Logger LOG = LoggerFactory.getLogger(LegalNoticeMailer.class);

  /** The advisory lock space of these notices ("LEGL"), the company is the second key. */
  private static final int LOCK_SPACE = 0x4C45474C;

  private static final String RECIPIENTS =
      "SELECT t.id AS tenant_id, t.name AS tenant_name, u.email FROM tenant t"
          + " JOIN tenant_member m ON m.tenant_id = t.id AND m.role = 'OWNER'"
          + " JOIN app_user u ON u.id = m.user_id"
          + " WHERE t.status = 'ACTIVE' AND u.email <> ''"
          + " AND NOT EXISTS (SELECT 1 FROM tenant_audit a WHERE a.tenant_id = t.id"
          + " AND a.action IN (:accepted, :notified) AND a.details = :versions)"
          + " ORDER BY t.id, u.email";

  private final LegalDocuments documents;
  private final MailProvider mail;
  private final DataSource owner;
  private final String publicUrl;

  /** An owner to tell. */
  record Recipient(int tenantId, String tenantName, String email) {}

  /**
   * @param documents the current versions
   * @param mail the operator's system mail account
   * @param publicUrl where the app is reached ({@code BILLERY_PUBLIC_URL}), linked in the mail
   */
  @Autowired
  public LegalNoticeMailer(
      LegalDocuments documents,
      MailProvider mail,
      @Value("${billery.public-url:}") String publicUrl) {
    this(
        documents,
        mail,
        Database.hasMigrationUser() ? Database.migrationDataSource() : null,
        publicUrl);
  }

  /**
   * With an explicit owner connection (tests, which have no {@code DB_MIGRATION_USER}).
   *
   * @param documents the current versions
   * @param mail the operator's system mail account
   * @param owner a connection as the owner of the tables, or {@code null}: then nothing is sent
   * @param publicUrl where the app is reached
   */
  public LegalNoticeMailer(
      LegalDocuments documents, MailProvider mail, DataSource owner, String publicUrl) {
    this.documents = documents;
    this.mail = mail;
    this.owner = owner;
    this.publicUrl = InvitationMailer.normalizeUrl(publicUrl);
  }

  /** The scheduled run. */
  @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT1H")
  public void scheduled() {
    try {
      int told = notifyOwners();
      if (told > 0) {
        LOG.info("Told the owners of {} companies about new terms / AV-Vertrag", told);
      }
    } catch (RuntimeException e) {
      LOG.warn("Notices about new terms / AV-Vertrag not sent: {}", e.getMessage());
    }
  }

  /**
   * Tells every active company that has neither accepted nor been told about the current versions.
   *
   * @return how many companies were told in this run
   */
  public int notifyOwners() {
    if (!documents.acceptanceRequired() || !mail.configured()) {
      return 0;
    }
    if (owner == null) {
      LOG.warn(
          "Notices about new terms need DB_MIGRATION_USER (the owner of the tables); not sent");
      return 0;
    }
    JdbcClient jdbc = JdbcClient.create(owner);
    TransactionTemplate transactions =
        new TransactionTemplate(new DataSourceTransactionManager(owner));
    String versions = documents.versionsKey();
    Map<Integer, List<Recipient>> byCompany = new LinkedHashMap<>();
    for (Recipient recipient :
        jdbc.sql(RECIPIENTS)
            .param("accepted", TenantAuditLog.LEGAL_ACCEPTED)
            .param("notified", TenantAuditLog.LEGAL_NOTIFIED)
            .param("versions", versions)
            .query(
                (rs, row) ->
                    new Recipient(
                        rs.getInt("tenant_id"), rs.getString("tenant_name"), rs.getString("email")))
            .list()) {
      byCompany.computeIfAbsent(recipient.tenantId(), id -> new ArrayList<>()).add(recipient);
    }
    int told = 0;
    for (List<Recipient> owners : byCompany.values()) {
      try {
        if (Boolean.TRUE.equals(transactions.execute(status -> tell(jdbc, owners, versions)))) {
          told++;
        }
      } catch (MailDeliveryFailed e) {
        LOG.warn(
            "Notice about new terms not sent to company {}, retried in an hour: {}",
            owners.get(0).tenantId(),
            InvitationMailer.failureSummary(e.getCause()));
      }
    }
    return told;
  }

  /** One company, inside its transaction: lock, check again, send, record. */
  private boolean tell(JdbcClient jdbc, List<Recipient> owners, String versions) {
    int tenant = owners.get(0).tenantId();
    boolean locked =
        jdbc.sql("SELECT pg_try_advisory_xact_lock(:space, :tenant)")
            .param("space", LOCK_SPACE)
            .param("tenant", tenant)
            .query(Boolean.class)
            .single();
    if (!locked || alreadyDone(jdbc, tenant, versions)) {
      return false;
    }
    for (Recipient recipient : owners) {
      try {
        mail.send(compose(recipient, documents, publicUrl));
      } catch (MailException e) {
        throw new MailDeliveryFailed(e);
      }
    }
    jdbc.sql(
            "INSERT INTO tenant_audit (tenant_id, action, details)"
                + " VALUES (:tenant, :action, :details)")
        .param("tenant", tenant)
        .param("action", TenantAuditLog.LEGAL_NOTIFIED)
        .param("details", versions)
        .update();
    return true;
  }

  private static boolean alreadyDone(JdbcClient jdbc, int tenant, String versions) {
    return jdbc.sql(
                "SELECT count(*) FROM tenant_audit WHERE tenant_id = :tenant"
                    + " AND action IN (:accepted, :notified) AND details = :versions")
            .param("tenant", tenant)
            .param("accepted", TenantAuditLog.LEGAL_ACCEPTED)
            .param("notified", TenantAuditLog.LEGAL_NOTIFIED)
            .param("versions", versions)
            .query(Integer.class)
            .single()
        > 0;
  }

  /**
   * The notice: German, plain text, sender left to the mail settings.
   *
   * @param owner whom it goes to, and for which company
   * @param documents the current documents
   * @param appUrl where the app is reached, may be empty
   * @return the message
   */
  static MailMessage compose(Recipient owner, LegalDocuments documents, String appUrl) {
    String company = InvitationMailer.clean(owner.tenantName());
    StringBuilder text = new StringBuilder();
    text.append("Hallo,\n\nfür Ihr Unternehmen „")
        .append(company)
        .append("“ in Billery gilt eine neue Fassung der Vertragsunterlagen:\n\n");
    if (documents.terms().configured()) {
      text.append("- AGB, Fassung ")
          .append(documents.terms().version())
          .append(": ")
          .append(documents.terms().url())
          .append('\n');
    }
    if (documents.dpa().configured()) {
      text.append("- AV-Vertrag, Fassung ")
          .append(documents.dpa().version())
          .append(": ")
          .append(documents.dpa().url())
          .append('\n');
    }
    text.append("\nBitte melden Sie sich an")
        .append(appUrl.isEmpty() ? "" : " (" + appUrl + ")")
        .append(" und stimmen Sie der neuen Fassung zu; Billery zeigt Ihnen dafür einen Hinweis.")
        .append(" Bis dahin können Sie wie gewohnt weiterarbeiten.\n")
        .append(documents.mailFooter());
    MailMessage message = new MailMessage();
    message.setTo(owner.email());
    message.setSubject("Neue Vertragsunterlagen für „" + company + "“ in Billery");
    message.setText(text.toString());
    return message;
  }

  /** A mail of a company could not be sent: its transaction is rolled back. */
  static final class MailDeliveryFailed extends RuntimeException {
    private static final long serialVersionUID = 1L;

    MailDeliveryFailed(MailException cause) {
      super(cause);
    }
  }
}
