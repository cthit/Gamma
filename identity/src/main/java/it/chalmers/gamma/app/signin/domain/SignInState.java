package it.chalmers.gamma.app.signin.domain;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

public final class SignInState {
  private SignInState() {}

  public enum Requirement {
    PASSKEY,
    PASSWORD_AND_TOTP,
    PASSWORD_AND_EMAIL,
    ADMIN_ENROLLMENT;

    public static Requirement forSession(
        boolean admin, boolean password, boolean totp, boolean enrollingFirstPasskey) {
      if (!password || (admin && !enrollingFirstPasskey)) return PASSKEY;
      if (totp) return PASSWORD_AND_TOTP;
      return admin ? ADMIN_ENROLLMENT : PASSWORD_AND_EMAIL;
    }
  }

  public enum Setup {
    NEEDS_KEY,
    NEEDS_KEY_THEN_PASSWORD,
    CHOOSE_METHOD,
    PASSWORD_ONLY,
    COMPLETE;

    public static Setup resume(boolean done, boolean needsKey, boolean passwordOnly) {
      if (done) return COMPLETE;
      if (needsKey) return passwordOnly ? NEEDS_KEY_THEN_PASSWORD : NEEDS_KEY;
      return passwordOnly ? PASSWORD_ONLY : CHOOSE_METHOD;
    }

    public Optional<Setup> saveKey() {
      return switch (this) {
        case NEEDS_KEY -> Optional.of(CHOOSE_METHOD);
        case NEEDS_KEY_THEN_PASSWORD -> Optional.of(PASSWORD_ONLY);
        case CHOOSE_METHOD, PASSWORD_ONLY, COMPLETE -> Optional.empty();
      };
    }

    public boolean canRegisterPasskey() {
      return this == CHOOSE_METHOD;
    }

    public boolean canSetPassword() {
      return this == CHOOSE_METHOD || this == PASSWORD_ONLY;
    }
  }

  public enum Account {
    ADMIN,
    LOCKED,
    MEMBER;

    public static Account of(boolean admin, boolean locked) {
      if (admin) return ADMIN;
      return locked ? LOCKED : MEMBER;
    }

    public Optional<Recovery> recover(UserId user) {
      return allowsRecovery() ? Optional.of(new Recovery(user)) : Optional.empty();
    }

    public boolean allowsRecovery() {
      return this == MEMBER;
    }
  }

  public static final class Recovery {
    private final UserId user;

    private Recovery(UserId user) {
      this.user = Objects.requireNonNull(user);
    }

    public UserId user() {
      return user;
    }
  }

  public static boolean canRemovePasskey(boolean admin, int count, BooleanSupplier hasPassword) {
    return count > 0 && (admin || count > 1 || hasPassword.getAsBoolean());
  }

  public static boolean isLastPasskey(List<Passkey> keys, String credentialId) {
    return keys.size() == 1 && keys.getFirst().credentialId().equals(credentialId);
  }

  public static boolean needsRecoveryKey(boolean totp, boolean emailRecovery) {
    return totp || !emailRecovery;
  }
}
