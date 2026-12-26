package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import it.chalmers.gamma.signin.Passkey;
import it.chalmers.gamma.signin.methods.PendingRecoveryKey.Purpose;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.jspecify.annotations.Nullable;

/** What the pages about how people sign in have in common. */
final class SecurityMessages {

  private static final ZoneId ZONE = ZoneId.of("Europe/Stockholm");

  static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private SecurityMessages() {}

  static it.chalmers.gamma.rpc.v1.Passkey passkey(Passkey passkey) {
    return it.chalmers.gamma.rpc.v1.Passkey.newBuilder()
        .setCredentialId(passkey.credentialId())
        .setLabel(passkey.label())
        .setAdded(date(passkey.created()))
        .setLastUsed(date(passkey.lastUsed(), DATE_TIME))
        .build();
  }

  /** Empty if it is not known. */
  static String date(@Nullable Instant instant) {
    return date(instant, DATE);
  }

  private static String date(@Nullable Instant instant, DateTimeFormatter formatter) {
    return instant == null ? "" : formatter.format(instant.atZone(ZONE));
  }

  static String groupsOfFour(String value) {
    return String.join(" ", value.split("(?<=\\G.{4})"));
  }

  static RecoveryKeyPurpose purpose(Purpose purpose) {
    return switch (purpose) {
      case REPLACE -> RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_REPLACE;
      case DISABLE_EMAIL_RECOVERY -> RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_DISABLE_EMAIL_RECOVERY;
      case ENABLE_TOTP -> RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_ENABLE_TOTP;
      case SIGN_IN_SETUP -> RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_SIGN_IN_SETUP;
    };
  }

  static void checkTypedRecoveryKey(PendingRecoveryKey pending, String typed) {
    if (!pending.matches(typed)) {
      throw RpcException.invalidField(
          "recoveryKey",
          "That isn't the recovery key. Check what you saved, or go back to see it again.");
    }
  }

  static void checkNewPassword(String newPassword, String confirmPassword) {
    FieldErrors errors = new FieldErrors();
    if (NewPassword.RULE.problemWith(newPassword) != null) {
      errors.add(
          "newPassword",
          newPassword != null && newPassword.length() >= 12
              ? "The password is too long. Use at most 72 characters, fewer with accented letters."
              : "The password must be at least 12 characters long.");
    } else if (!newPassword.equals(confirmPassword)) {
      errors.add("confirmPassword", "The passwords were not the same.");
    }
    errors.throwIfAny();
  }
}
