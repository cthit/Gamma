package it.chalmers.gamma.testing;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Puts the starting point of a test straight into the database, so that a test of one feature does
 * not depend on the code of another. What there is to choose from is in the four interfaces.
 */
public record Given(JdbcTemplate db) implements GivenPeople, GivenClients {

  /** The password of every {@link Person}. */
  public static final String PASSWORD = "correct horse battery";

  public record Client(UUID uuid, String name, String clientId, String secret, String redirectUri) {
    public String id() {
      return this.uuid.toString();
    }
  }

  public record ApiKey(UUID uuid, String token) {
    public String id() {
      return this.uuid.toString();
    }

    String authorization() {
      return "pre-shared " + this.uuid + ":" + this.token;
    }
  }

  /** A text in Swedish and English, which descriptions and names of posts refer to. */
  public UUID text(String sv, String en) {
    var id = UUID.randomUUID();
    this.db.update("INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)", id, sv, en);
    return id;
  }

  /** Quicker to check than the hashes that Gamma makes, which matters for passwords and keys. */
  static String quickHash(String secret) {
    return "{bcrypt}" + new BCryptPasswordEncoder(4).encode(secret);
  }
}
