package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.db.Row;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A key that a phone, a computer or a security key holds, and that signs its owner in. */
public record Passkey(
    String credentialId, String label, @Nullable Instant created, @Nullable Instant lastUsed) {

  /** The name its owner gives it, to tell their passkeys apart. */
  static final Rule LABEL =
      Rule.that(
          label -> label != null && !label.isBlank() && label.length() <= 60,
          "Must be between 1 and 60");

  static Passkey read(Row row) {
    return new Passkey(
        row.text("credential_id"), row.text("label"), row.time("created"), row.time("last_used"));
  }
}
