package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.SessionState;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
        if (shown.contains(Factor.TOTP)) options.add(List.of(Factor.PASSWORD, Factor.TOTP));
      }
    }
    boolean passwordFirst =
        shown.contains(Factor.PASSWORD) || (!shown.contains(Factor.PASSKEY) && !this.hasPasskey);
    if (passwordFirst) options.addLast(withPasskey);
    else options.addFirst(withPasskey);
    return options;
  }

  public boolean allowsRecovery() {
    return !this.admin && !this.locked;
  }

  boolean allowsRecoveryByEmail() {
    return allowsRecovery() && this.emailRecovery;
  }

  public boolean canSetUpPasskeyByEmail() {
    return allowsRecoveryByEmail() && !this.hasTotp;
  }

  boolean needsRecoveryKey() {
    return this.hasTotp || !this.emailRecovery;
  }
}
