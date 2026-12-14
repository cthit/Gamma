package it.chalmers.gamma.adapter.secondary.jdbc.datadeletion;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRecipientRepository;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class DataDeletionRecipientRepositoryAdapter implements DataDeletionRecipientRepository {
  private final JdbcTemplate db;

  public DataDeletionRecipientRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void add(Email email) throws RecipientAlreadyExistsException {
    if (db.update(
            "INSERT INTO g_data_deletion_recipient(email,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
            email.value().trim().toLowerCase())
        == 0) throw new RecipientAlreadyExistsException();
  }

  @Override
  public void remove(Email email) throws RecipientNotFoundException {
    if (db.update(
            "DELETE FROM g_data_deletion_recipient WHERE email=?",
            email.value().trim().toLowerCase())
        == 0) throw new RecipientNotFoundException();
  }

  @Override
  public List<Email> getAll() {
    return db.queryForList("SELECT email FROM g_data_deletion_recipient", String.class).stream()
        .sorted()
        .map(Email::new)
        .toList();
  }
}
