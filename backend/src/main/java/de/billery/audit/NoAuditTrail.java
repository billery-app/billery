package de.billery.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Self-host and desktop: one user, no administration log; nothing is recorded. */
@Component
@Profile("!saas")
public class NoAuditTrail implements AuditTrail {

  @Override
  public void gobdExportRequested(LocalDate from, LocalDate to, boolean withFiles) {
    // nothing to record
  }

  @Override
  public void gobdExportRefused(LocalDate from, LocalDate to, boolean withFiles, String reason) {
    // nothing to record
  }

  @Override
  public void gobdExportFinished(
      LocalDate from, LocalDate to, boolean withFiles, int documents, String problem) {
    // nothing to record
  }

  @Override
  public void companyExportRequested() {
    // one user: nothing to record
  }

  @Override
  public void companyExportRefused(String reason) {
    // one user: nothing to record
  }

  @Override
  public void companyExportFinished(String problem) {
    // one user: nothing to record
  }

  @Override
  public void companyImported(String summary) {
    // one user: nothing to record
  }

  @Override
  public void datevExported(LocalDate from, LocalDate to, int documents, boolean viaLink) {
    // one user: nothing to record (a link's downloads are counted on the link)
  }

  @Override
  public void datevLinkCreated(
      LocalDateTime expiresAt, LocalDate periodFrom, LocalDate periodTo, boolean withPin) {
    // one user: nothing to record
  }

  @Override
  public void datevLinkRevoked(int id) {
    // one user: nothing to record
  }

  @Override
  public void datevLinkLocked(int id) {
    // one user: nothing to record (the link shows it is locked)
  }
}
