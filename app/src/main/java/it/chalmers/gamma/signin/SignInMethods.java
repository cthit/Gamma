package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.SessionState;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * How someone can sign in, and what they must therefore show to be signed in.
 *
 * <ul>
 *   <li>A passkey is always enough.
 *   <li>A password also takes a code: from the authenticator app if there is one, otherwise one
 *       that is mailed.
 *   <li>Administrators need a passkey. While they have none, their password lets them add one, and
 *       nothing else.
 * </ul>
 *
 * @param emailRecovery whether it is on, also for an administrator. Ask {@link
 *     #allowsRecoveryByEmail} whether it helps them.
 */
public record SignInMethods(
    UserId user,
    boolean admin,
    boolean hasPassword,
    boolean hasPasskey,
    boolean hasTotp,
    boolean emailRecovery,
    boolean locked,
    SessionState sessions) {

  enum Requirement {
    PASSKEY,
    PASSWORD_AND_TOTP,
    PASSWORD_AND_EMAIL,
    /** For an administrator who adds their first passkey. */
    PASSWORD_FOR_FIRST_ADMIN_PASSKEY
  }

  Requirement requirement(boolean addingPasskey) {
    boolean addingFirstPasskey = addingPasskey && !this.hasPasskey;
    if (!this.hasPassword || (this.admin && !addingFirstPasskey)) return Requirement.PASSKEY;
    if (this.hasTotp) return Requirement.PASSWORD_AND_TOTP;
    return this.admin
        ? Requirement.PASSWORD_FOR_FIRST_ADMIN_PASSKEY
        : Requirement.PASSWORD_AND_EMAIL;
  }

  boolean needsEmailCode() {
    return requirement(false) == Requirement.PASSWORD_AND_EMAIL;
  }

  /**
   * The combinations of factors that are enough.
   *
   * <p>The first one decides which step someone who lacks something is sent to. It is the one they
   * have begun, or else the passkey if they have one.
   */
  List<List<Factor>> factorsInPromptOrder(boolean addingPasskey, Set<Factor> shown) {
    var withPasskey = List.of(Factor.PASSKEY);
    var options = new ArrayList<List<Factor>>();
    switch (requirement(addingPasskey)) {
      case PASSKEY -> {
        return List.of(withPasskey);
      }
      case PASSWORD_FOR_FIRST_ADMIN_PASSKEY -> options.add(List.of(Factor.PASSWORD));
      case PASSWORD_AND_TOTP -> options.add(List.of(Factor.PASSWORD, Factor.TOTP));
      case PASSWORD_AND_EMAIL -> {
        options.add(List.of(Factor.PASSWORD, Factor.EMAIL));
        // A session that was confirmed with an app still counts after the app is gone.
        if (shown.contains(Factor.TOTP)) options.add(List.of(Factor.PASSWORD, Factor.TOTP));
      }
    }
    boolean passwordFirst =
        shown.contains(Factor.PASSWORD) || (!shown.contains(Factor.PASSKEY) && !this.hasPasskey);
    if (passwordFirst) options.addLast(withPasskey);
    else options.addFirst(withPasskey);
    return options;
  }

  /** Whether a recovery key or an administrator can let them in again. */
  public boolean allowsRecovery() {
    return !this.admin && !this.locked;
  }

  /** Whether a mailed link can. */
  public boolean allowsRecoveryByEmail() {
    return allowsRecovery() && this.emailRecovery;
  }

  /**
   * Whether a mailed link is not enough to get back in. With an authenticator app it never is,
   * since the link does not replace the app.
   */
  boolean needsRecoveryKey() {
    return this.hasTotp || !this.emailRecovery;
  }
}
