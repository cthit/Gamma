package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import it.chalmers.gamma.adapter.secondary.jdbc.secret.EncryptedText;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class TotpSecretCipher {
  private final EncryptedText cipher;

  public TotpSecretCipher(MasterSecret secret) {
    cipher = new EncryptedText(secret, "Gamma TOTP secret v1");
  }

  public String encrypt(UUID userId, String secret) {
    return cipher.encrypt(userId, secret);
  }

  public String decrypt(UUID userId, String stored) {
    return cipher.decrypt(userId, stored);
  }
}
