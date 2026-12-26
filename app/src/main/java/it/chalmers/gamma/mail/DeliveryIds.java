package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.MasterSecret;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

final class DeliveryIds {
  private final SecretKey digestKey;
  private final SecretKey challengeKey;

  DeliveryIds(MasterSecret secret) {
    this.digestKey = secret.deriveHmacKey("Gamma daily digest id v1");
    this.challengeKey = secret.deriveHmacKey("Gamma mail challenge id v1");
  }

  UUID digest(LocalDate date, Email recipient) {
    return stableId(this.digestKey, date + "|" + recipient.value());
  }

  UUID challenge(Challenge challenge) {
    return stableId(this.challengeKey, challengeSlot(challenge));
  }

  UUID attempt(Challenge challenge) {
    if (challenge.attempt() == null) return UUID.randomUUID();
    return stableId(this.challengeKey, challengeSlot(challenge) + "|" + challenge.attempt());
  }

  private static String challengeSlot(Challenge challenge) {
    return challenge.flow().name() + "|" + challenge.owner();
  }

  private static UUID stableId(SecretKey key, String identity) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      var bytes = ByteBuffer.wrap(mac.doFinal(identity.getBytes(StandardCharsets.UTF_8)));
      return new UUID(bytes.getLong(), bytes.getLong());
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }
}
