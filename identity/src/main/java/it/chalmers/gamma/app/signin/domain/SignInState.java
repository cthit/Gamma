package it.chalmers.gamma.app.signin.domain;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

public sealed interface SignInState {
  enum Requirement {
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

  enum Password implements SignInState {
    PASSWORD,
    PASSWORD_AND_TOTP;

    public Optional<Password> enableTotp(boolean hasRecoveryKey) {
      return hasRecoveryKey ? Optional.of(PASSWORD_AND_TOTP) : Optional.empty();
    }

    public static Optional<Password> confirmed(boolean hasPassword, BooleanSupplier matches) {
      return hasPassword && matches.getAsBoolean() ? Optional.of(PASSWORD) : Optional.empty();
    }
  }

  record Passkeys(int count) implements SignInState {
    public Passkeys {
      if (count < 1) throw new IllegalArgumentException("At least one passkey is required");
    }

    public Optional<Password> replaceLast(boolean selectedKeyExists) {
      return count == 1 && selectedKeyExists ? Optional.of(Password.PASSWORD) : Optional.empty();
    }

    public Optional<SignInState> remove(boolean passwordRemains) {
      if (count > 1) return Optional.of(new Passkeys(count - 1));
      if (passwordRemains) return Optional.of(Password.PASSWORD);
      return Optional.empty();
    }
  }

  record Administrator(int passkeys) implements SignInState {
    public Administrator {
      if (passkeys < 0) throw new IllegalArgumentException("Negative passkey count");
    }

    public Administrator remove() {
      if (passkeys == 0) throw new IllegalStateException("No passkey to remove");
      return new Administrator(passkeys - 1);
    }
  }

  enum Setup implements SignInState {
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

    public Optional<Passkeys> registerPasskey() {
      return this == CHOOSE_METHOD ? Optional.of(new Passkeys(1)) : Optional.empty();
    }

    public Optional<Password> setPassword() {
      return switch (this) {
        case CHOOSE_METHOD -> Optional.of(Password.PASSWORD);
        case PASSWORD_ONLY -> Optional.of(Password.PASSWORD_AND_TOTP);
        case NEEDS_KEY, NEEDS_KEY_THEN_PASSWORD, COMPLETE -> Optional.empty();
      };
    }
  }

  enum Account {
    ADMIN,
    LOCKED,
    MEMBER;

    public static Account of(boolean admin, boolean locked) {
      if (admin) return ADMIN;
      return locked ? LOCKED : MEMBER;
    }

    public Optional<AdminRecovery> recover(UserId user) {
      return allowsRecovery() ? Optional.of(new AdminRecovery(user)) : Optional.empty();
    }

    public boolean allowsRecovery() {
      return this == MEMBER;
    }
  }

  final class AdminRecovery implements SignInState {
    private final UserId user;

    private AdminRecovery(UserId user) {
      this.user = Objects.requireNonNull(user);
    }

    public UserId user() {
      return user;
    }

    public Setup start() {
      return Setup.NEEDS_KEY;
    }
  }

  final class KeyReplacement {
    private final RecoveryKey key;

    private KeyReplacement(RecoveryKey key) {
      this.key = Objects.requireNonNull(key);
    }

    public RecoveryKey key() {
      return key;
    }

    public static Optional<KeyReplacement> issue(boolean admin, RecoveryKey key) {
      return admin ? Optional.empty() : Optional.of(new KeyReplacement(key));
    }
  }

  enum Recovery {
    EMAIL,
    EMAIL_AND_KEY,
    KEY;

    public boolean hasKey() {
      return this != EMAIL;
    }

    public static Recovery disableEmail(KeyReplacement replacement) {
      Objects.requireNonNull(replacement);
      return KEY;
    }

    public boolean emailEnabled() {
      return this != KEY;
    }

    public static Optional<Recovery> enableEmail(boolean needsVerification, boolean totp) {
      return needsVerification ? Optional.empty() : Optional.of(totp ? EMAIL_AND_KEY : EMAIL);
    }

    public static boolean retainKeyAfterPasskey(boolean admin, boolean email) {
      return !admin && !email;
    }
  }

  static Optional<Password> password(boolean admin, boolean present) {
    return !admin && present ? Optional.of(Password.PASSWORD) : Optional.empty();
  }

  static Optional<SignInState> removePasskey(
      boolean admin, int count, BooleanSupplier hasPassword) {
    if (count < 1) return Optional.empty();
    if (admin) return Optional.of(new Administrator(count).remove());
    return new Passkeys(count).remove(count == 1 && hasPassword.getAsBoolean());
  }

  static Optional<Passkeys> enrolled(int count) {
    return count > 0 ? Optional.of(new Passkeys(count)) : Optional.empty();
  }
}
