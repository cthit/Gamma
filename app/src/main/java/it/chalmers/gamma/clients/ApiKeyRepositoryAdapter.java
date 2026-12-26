package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.db.JdbcRows.*;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.PrettyName;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Texts;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ApiKeyRepositoryAdapter implements ApiKeyRepository {
  private final JdbcTemplate db;

  public ApiKeyRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  public static final String COLUMNS =
      "k.api_key_id,k.token,k.pretty_name AS key_name,k.key_type,kt.sv AS key_sv,kt.en AS key_en ";
  public static final String FROM = " g_api_key k JOIN g_text kt ON kt.text_id=k.description ";
  private static final String SELECT = "SELECT " + COLUMNS + " FROM " + FROM;

  public static ApiKey read(ResultSet r, int n) throws SQLException {
    return new ApiKey(
        new ApiKeyId(uuid(r, "api_key_id")),
        new PrettyName(r.getString("key_name")),
        new Text(r.getString("key_sv"), r.getString("key_en")),
        ApiKeyType.valueOf(r.getString("key_type")),
        new ApiKeyToken(r.getString("token")));
  }

  @Override
  public void create(ApiKey key) {
    try {
      db.update(
          """
          INSERT INTO g_api_key(api_key_id,token,pretty_name,key_type,description,version,created_at,updated_at)
          VALUES(?,?,?,?,?,0,now(),now())
          """,
          key.id().value(),
          key.apiKeyToken().value(),
          key.prettyName().value(),
          key.keyType().name(),
          Texts.insert(db, key.description()));
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_api_key_pkey")) throw new ApiKeyAlreadyExistRuntimeException();
      throw e;
    }
  }

  @Override
  public void delete(ApiKeyId key) throws ApiKeyNotFoundException {
    if (db.update("DELETE FROM g_api_key WHERE api_key_id=?", key.value()) == 0)
      throw new ApiKeyNotFoundException();
  }

  @Override
  public List<ApiKey> getAll() {
    return db.query(SELECT, ApiKeyRepositoryAdapter::read);
  }

  @Override
  public Optional<ApiKey> getById(ApiKeyId id) {
    return one(db, SELECT + " WHERE k.api_key_id=?", ApiKeyRepositoryAdapter::read, id.value());
  }

  @Override
  public boolean isOwnedBy(ApiKeyId id, UserId user) {
    return exists(
        db,
        "SELECT 1 FROM g_client c JOIN g_client_api_key k USING (client_uid) WHERE k.api_key_id=? AND c.created_by=?",
        id.value(),
        user.value());
  }

  @Override
  public void setNewGeneratedToken(ApiKeyId id, ApiKeyToken token) {
    if (db.update("UPDATE g_api_key SET token=? WHERE api_key_id=?", token.value(), id.value())
        == 0) throw new NoSuchElementException();
  }
}
