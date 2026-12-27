package de.billery.saas.provisioning;

import de.billery.export.ProcedureTeam;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** The team of the active company, for everyone who may download the tax audit package. */
@Component
@Profile("saas")
public class SaasProcedureTeam implements ProcedureTeam {
  private final MemberService team;
  private final boolean s3;

  /** Only the storage kind belongs in the documentation. */
  public SaasProcedureTeam(
      MemberService team,
      @Value("${billery.files.store:${BILLERY_FILES_STORE:local}}") String store) {
    this.team = team;
    s3 = "s3".equalsIgnoreCase(store.trim());
  }

  @Override
  public List<String> members() {
    return team.listForAudit().stream().map(m -> m.email() + " – " + m.role()).toList();
  }

  @Override
  public boolean objectStorage() {
    return s3;
  }
}
