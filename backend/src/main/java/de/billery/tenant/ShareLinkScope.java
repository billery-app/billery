package de.billery.tenant;

import java.util.function.Supplier;

/**
 * Where an unauthenticated share-link request works (#73): the company the link belongs to. The
 * link endpoint has no user and no company header; the token's hash alone decides. Self-host and
 * desktop have one company. The SaaS implementation asks the database which company holds a usable
 * link with that hash and runs the work in that company's context, under row-level security, so the
 * request can never read another company's data.
 */
@FunctionalInterface
public interface ShareLinkScope {

  /**
   * Runs work in the company of a link.
   *
   * @param tokenHash SHA-256 of the token
   * @param work what to do there
   * @param <T> the result
   * @return the work's result, or null when no link that is neither revoked nor expired has that
   *     hash (or its company is closed); then the work has not run
   */
  <T> T inCompanyOf(String tokenHash, Supplier<T> work);
}
