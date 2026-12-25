package it.chalmers.gamma.adapter.secondary.jdbc;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Text;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

public final class Texts {
  private Texts() {}

  public static UUID insert(JdbcTemplate db, Text text) {
    UUID id = UUID.randomUUID();
    db.update(
        "INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)",
        id,
        text.sv().value(),
        text.en().value());
    return id;
  }

  public static void update(JdbcTemplate db, UUID id, Text text) {
    requireUpdated(
        db.update(
            "UPDATE g_text SET sv=?,en=? WHERE text_id=?",
            text.sv().value(),
            text.en().value(),
            id));
  }
}
