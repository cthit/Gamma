package it.chalmers.gamma.testing;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public record Given(JdbcTemplate db) implements GivenPeople, GivenClients {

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

  public UUID text(String sv, String en) {
    var id = UUID.randomUUID();
    this.db.update("INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)", id, sv, en);
    return id;
  }

  static String quickHash(String secret) {
    return "{bcrypt}" + new BCryptPasswordEncoder(4).encode(secret);
  }
}
