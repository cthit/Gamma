package it.chalmers.gamma.adapter.secondary.jdbc.apikey;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.Texts;
import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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
      """
      k.api_key_id,k.version AS key_version,k.token,k.pretty_name AS key_name,
      k.restrict_super_group_types,kt.sv AS key_sv,kt.en AS key_en,
      ARRAY(SELECT s.scope FROM g_api_key_scope s WHERE s.api_key_id=k.api_key_id ORDER BY s.scope) AS key_scopes
      """;
  public static final String FROM = " g_api_key k JOIN g_text kt ON kt.text_id=k.description ";
  private static final String SELECT = "SELECT " + COLUMNS + " FROM " + FROM;

  public static ApiKey read(ResultSet r, int n) throws SQLException {
    var array = r.getArray("key_scopes");
    Set<ApiKeyScope> scopes =
        array == null
            ? Set.of()
            : Arrays.stream((String[]) array.getArray())
                .map(ApiKeyScope::fromValue)
                .collect(Collectors.toUnmodifiableSet());
    return new ApiKey(
        new ApiKeyId(uuid(r, "api_key_id")),
        r.getInt("key_version"),
        new PrettyName(r.getString("key_name")),
        new Text(r.getString("key_sv"), r.getString("key_en")),
        scopes,
        r.getBoolean("restrict_super_group_types"),
        new ApiKeyToken(r.getString("token")));
  }

  @Override
  public void create(ApiKey key) {
    try {
      db.update(
          """
          INSERT INTO g_api_key(
            api_key_id,token,pretty_name,description,restrict_super_group_types,
            version,directory_settings_version,provision_settings_version,created_at,updated_at
          )
          VALUES(?,?,?,?,?,0,0,0,now(),now())
          """,
          key.id().value(),
          key.apiKeyToken().value(),
          key.prettyName().value(),
          Texts.insert(db, key.description()),
          key.restrictSuperGroupTypes());
      insertScopes(key.id(), key.scopes());
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_api_key_pkey")) throw new ApiKeyAlreadyExistRuntimeException();
      throw e;
    }
  }

  @Override
  public int setScopes(ApiKeyId key, int version, Set<ApiKeyScope> scopes) {
    int updated =
        db.update(
            """
            UPDATE g_api_key SET version=version+1,updated_at=clock_timestamp()
            WHERE api_key_id=? AND version=?
            """,
            key.value(),
            version);
    if (updated == 0) throw new StaleDomainObjectException();
    db.update("DELETE FROM g_api_key_scope WHERE api_key_id=?", key.value());
    insertScopes(key, scopes);
    if (!ApiKeyScope.usesProvisionSettings(scopes)) {
      db.update("DELETE FROM g_api_key_provision_super_group_type WHERE api_key_id=?", key.value());
    }
    if (!ApiKeyScope.usesDirectoryFilter(scopes)) {
      db.update("DELETE FROM g_api_key_directory_super_group_type WHERE api_key_id=?", key.value());
    }
    return version + 1;
  }

  private void insertScopes(ApiKeyId id, Set<ApiKeyScope> scopes) {
    if (scopes.isEmpty()) return;
    db.update(
        """
        INSERT INTO g_api_key_scope(api_key_id,scope,created_at)
        SELECT ?,scope,now() FROM unnest(?::text[]) AS chosen(scope)
        """,
        id.value(),
        (Object) scopes.stream().map(ApiKeyScope::value).toArray(String[]::new));
  }

  @Override
  public void delete(ApiKeyId key) throws ApiKeyNotFoundException {
    if (db.update("DELETE FROM g_api_key WHERE api_key_id=?", key.value()) == 0)
      throw new ApiKeyNotFoundException();
  }

  @Override
  public List<ApiKey> getAll() {
    return db.query(
        SELECT + " ORDER BY k.pretty_name, k.api_key_id", ApiKeyRepositoryAdapter::read);
  }

  @Override
  public Optional<ApiKey> getById(ApiKeyId id) {
    return one(db, SELECT + " WHERE k.api_key_id=?", ApiKeyRepositoryAdapter::read, id.value());
  }

  @Override
  public void setNewGeneratedToken(ApiKeyId id, ApiKeyToken token) {
    if (db.update("UPDATE g_api_key SET token=? WHERE api_key_id=?", token.value(), id.value())
        == 0) throw new NoSuchElementException();
  }
}
