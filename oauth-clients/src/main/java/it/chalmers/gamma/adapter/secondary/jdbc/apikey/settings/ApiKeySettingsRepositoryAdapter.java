package it.chalmers.gamma.adapter.secondary.jdbc.apikey.settings;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyInfoSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ApiKeySettingsRepositoryAdapter implements ApiKeySettingsRepository {
  private final JdbcTemplate db;

  public ApiKeySettingsRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  private void create(ApiKeyId id, ApiKeyType type) {
    if (db.update(
            """
            INSERT INTO g_api_key_settings(settings_id,api_key_id,version,created_at,updated_at)
            SELECT ?,api_key_id,0,now(),now() FROM g_api_key WHERE api_key_id=? AND key_type=?
            """,
            UUID.randomUUID(),
            id.value(),
            type.name())
        != 1) throw new IllegalStateException("Unexpected api key type");
  }

  @Override
  public void createEmptyAccountScaffoldSettings(ApiKeyId id) {
    create(id, ApiKeyType.ACCOUNT_SCAFFOLD);
  }

  @Override
  public void createEmptyInfoSettings(ApiKeyId id) {
    create(id, ApiKeyType.INFO);
  }

  private ApiKeyAccountScaffoldSettings read(ApiKeyId id, ApiKeyType type) {
    return db.query(
        """
        SELECT s.version,t.super_group_type_name,m.settings_id IS NOT NULL AS managed
        FROM g_api_key_settings s JOIN g_api_key k USING(api_key_id)
        LEFT JOIN g_api_key_to_super_group_type t USING(settings_id)
        LEFT JOIN g_api_key_account_scaffold_requires_managed m USING(settings_id,super_group_type_name)
        WHERE k.api_key_id=? AND k.key_type=?
        """,
        rs -> {
          if (!rs.next()) throw new IllegalStateException("Unexpected api key type");
          int version = rs.getInt("version");
          List<ApiKeyAccountScaffoldSettings.Row> rows = new ArrayList<>();
          do {
            var name = rs.getString("super_group_type_name");
            if (name != null)
              rows.add(
                  new ApiKeyAccountScaffoldSettings.Row(
                      new SuperGroupType(name), rs.getBoolean("managed")));
          } while (rs.next());
          return new ApiKeyAccountScaffoldSettings(version, List.copyOf(rows));
        },
        id.value(),
        type.name());
  }

  @Override
  public ApiKeyAccountScaffoldSettings getAccountScaffoldSettings(ApiKeyId id) {
    return read(id, ApiKeyType.ACCOUNT_SCAFFOLD);
  }

  @Override
  public ApiKeyInfoSettings getInfoSettings(ApiKeyId id) {
    var settings = read(id, ApiKeyType.INFO);
    return new ApiKeyInfoSettings(
        settings.version(),
        settings.superGroupTypes().stream().map(ApiKeyAccountScaffoldSettings.Row::type).toList());
  }

  private UUID replace(ApiKeyId key, ApiKeyType type, int version, List<SuperGroupType> types) {
    var id =
        one(
                db,
                """
                UPDATE g_api_key_settings s SET version=coalesce(s.version, 0)+1,updated_at=clock_timestamp()
                FROM g_api_key k WHERE s.api_key_id=k.api_key_id AND k.api_key_id=? AND k.key_type=? AND coalesce(s.version, 0)=?
                RETURNING s.settings_id
                """,
                (r, n) -> uuid(r, "settings_id"),
                key.value(),
                type.name(),
                version)
            .orElseThrow(StaleDomainObjectException::new);
    db.update("DELETE FROM g_api_key_to_super_group_type WHERE settings_id=?", id);
    try {
      db.update(
          """
          INSERT INTO g_api_key_to_super_group_type(settings_id,super_group_type_name,created_at)
          SELECT ?,name,now() FROM unnest(?::text[]) AS chosen(name)
          """,
          id,
          (Object) types.stream().map(SuperGroupType::value).toArray(String[]::new));
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_api_key_to_super_group_type_super_group_type_name_fkey"))
        throw new SuperGroupTypeNotFoundRuntimeException();
      throw e;
    }
    return id;
  }

  @Override
  public int setAccountScaffoldSettings(ApiKeyId key, ApiKeyAccountScaffoldSettings settings) {
    var id =
        replace(
            key,
            ApiKeyType.ACCOUNT_SCAFFOLD,
            settings.version(),
            settings.superGroupTypes().stream()
                .map(ApiKeyAccountScaffoldSettings.Row::type)
                .toList());
    db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,super_group_type_name,created_at)
        SELECT ?,name,now() FROM unnest(?::text[]) AS managed(name)
        """,
        id,
        (Object)
            settings.superGroupTypes().stream()
                .filter(ApiKeyAccountScaffoldSettings.Row::requiresManaged)
                .map(row -> row.type().value())
                .toArray(String[]::new));
    return settings.version() + 1;
  }

  @Override
  public int setInfoSettings(ApiKeyId key, ApiKeyInfoSettings settings) {
    replace(key, ApiKeyType.INFO, settings.version(), settings.superGroupTypes());
    return settings.version() + 1;
  }
}
