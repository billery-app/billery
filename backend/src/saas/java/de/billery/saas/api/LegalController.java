package de.billery.saas.api;

import de.billery.saas.provisioning.LegalAcceptance;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The terms and the AV-Vertrag of the active company (#36, {@link LegalAcceptance}): whether the
 * current versions are accepted, and the owner accepting a new version.
 */
@RestController
@Profile("saas")
public class LegalController {

  private final LegalAcceptance legal;

  /**
   * @param legal the acceptances
   */
  public LegalController(LegalAcceptance legal) {
    this.legal = legal;
  }

  /**
   * Body of {@code POST /api/tenant/legal/accept}.
   *
   * @param termsVersion the version of the terms the owner accepted
   * @param dpaVersion the version of the AV-Vertrag the owner accepted
   */
  public record AcceptRequest(String termsVersion, String dpaVersion) {}

  /**
   * @return the state of the active company ({@link LegalAcceptance#state()}); every role reads it
   */
  @GetMapping("/api/tenant/legal")
  public Map<String, Object> legalState() {
    return legal.state();
  }

  /**
   * The owner accepts the current versions.
   *
   * @param request the versions the owner ticked
   * @return the state afterwards; 403 for anyone but an owner, 400 for versions that are not
   *     current
   */
  @PostMapping("/api/tenant/legal/accept")
  public Map<String, Object> acceptLegal(@RequestBody AcceptRequest request) {
    return legal.accept(request.termsVersion(), request.dpaVersion());
  }
}
