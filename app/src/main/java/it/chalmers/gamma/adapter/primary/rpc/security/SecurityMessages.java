package it.chalmers.gamma.adapter.primary.rpc.security;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword.UnencryptedPasswordValidator;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

final class SecurityMessages {

  private static final ZoneId ZONE = ZoneId.of("Europe/Stockholm");

  static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private SecurityMessages() {}

  static it.chalmers.gamma.rpc.v1.Passkey passkey(Passkey passkey) {
    return it.chalmers.gamma.rpc.v1.Passkey.newBuilder()
        .setCredentialId(passkey.credentialId())
        .setLabel(passkey.label())
        .setAdded(date(passkey.created(), DATE))
        .setLastUsed(date(passkey.lastUsed(), DATE_TIME))
        .build();
  }

  static String date(Instant instant, DateTimeFormatter formatter) {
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

  static void checkNewPassword(String newPassword, String confirmPassword) {
    FieldErrors errors = new FieldErrors();
    if (new UnencryptedPasswordValidator().validate(newPassword) instanceof FailedValidation) {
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
