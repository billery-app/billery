package de.billery.tenant;

import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Self-host and desktop: there is one company, so a link's work runs as it is; the service itself
 * refuses an unknown, revoked, expired or locked link.
 */
@Component
@Profile("!saas")
public class LocalShareLinkScope implements ShareLinkScope {

  @Override
  public <T> T inCompanyOf(String tokenHash, Supplier<T> work) {
    return work.get();
  }
}
