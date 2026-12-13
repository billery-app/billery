package de.billery.saas.identity;

/**
 * Optional account provisioning for deployments with closed registration. An adapter may arrange
 * sign-in at the identity provider. Only accepting the Billery invitation grants membership.
 */
@FunctionalInterface
public interface InvitationAccounts {

  /** What the mailer needs to tell the inviter or the invited person. */
  enum Result {
    /** Send the regular invitation with the sign-in instructions. */
    READY,
    /** The provider has arranged a separate message to set up sign-in. */
    INVITED,
    /** A disabled or locked account needs operator intervention. */
    UNAVAILABLE,
    /** The provider could not confirm or prepare the account. */
    FAILED
  }

  /**
   * Prepares sign-in after the invitation mail quota was granted.
   *
   * @param email the normalized address from the invitation
   * @return the mail outcome, including provider errors
   */
  Result prepare(String email);
}
