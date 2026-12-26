package it.chalmers.gamma.platform.db;

import it.chalmers.gamma.platform.Text;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The texts that are kept apart from what they describe. The database deletes a text when what it
 * describes is deleted.
 */
@Component
public class Texts {
  private final Db db;

  Texts(Db db) {
    this.db = db;
  }

  public UUID add(Text text) {
    var id = UUID.randomUUID();
    this.db.update("INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)", id, text.sv(), text.en());
    return id;
  }

  public void change(UUID id, Text text) {
    this.db.updateOne("UPDATE g_text SET sv=?,en=? WHERE text_id=?", text.sv(), text.en(), id);
  }

  public static UUID insert(JdbcTemplate db, Text text) {
    return new Texts(new Db(db)).add(text);
  }

  public static void update(JdbcTemplate db, UUID id, Text text) {
    new Texts(new Db(db)).change(id, text);
  }
}
