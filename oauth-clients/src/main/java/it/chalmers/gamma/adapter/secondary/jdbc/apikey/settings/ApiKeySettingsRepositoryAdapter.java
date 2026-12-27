package it.chalmers.gamma.adapter.secondary.jdbc.apikey.settings;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyDirectorySettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyProvisionSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import java.util.ArrayList;
import java.util.List;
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

  @Override
  public ApiKeyDirectorySettings getDirectorySettings(ApiKeyId id) {
    return db.query(
        """
        SELECT k.directory_settings_version, k.restrict_super_group_types, dt.super_group_type_name
        FROM g_api_key k
        LEFT JOIN g_api_key_directory_super_group_type dt USING (api_key_id)
        WHERE k.api_key_id=?
        ORDER BY dt.super_group_type_name
        """,
        rs -> {
          if (!rs.next()) throw new IllegalStateException("API key not found");
          int version = rs.getInt("directory_settings_version");
          boolean restrict = rs.getBoolean("restrict_super_group_types");
          List<SuperGroupType> types = new ArrayList<>();
          do {
            var name = rs.getString("super_group_type_name");
            if (name != null) types.add(new SuperGroupType(name));
          } while (rs.next());
          return new ApiKeyDirectorySettings(version, restrict, List.copyOf(types));
        },
        id.value());
  }

  @Override
  public int setDirectorySettings(ApiKeyId id, ApiKeyDirectorySettings settings) {
    int updated =
        db.update(
            """
            UPDATE g_api_key
            SET directory_settings_version = directory_settings_version + 1,
                restrict_super_group_types = ?,
                updated_at = clock_timestamp()
            WHERE api_key_id = ? AND directory_settings_version = ?
            """,
            settings.restrictSuperGroupTypes(),
            id.value(),
            settings.version());
    if (updated == 0) throw new StaleDomainObjectException();
    db.update("DELETE FROM g_api_key_directory_super_group_type WHERE api_key_id=?", id.value());
    if (!settings.superGroupTypes().isEmpty()) {
      try {
        db.update(
            """
            INSERT INTO g_api_key_directory_super_group_type(api_key_id,super_group_type_name,created_at)
            SELECT ?,name,now() FROM unnest(?::text[]) AS chosen(name)
            """,
            id.value(),
            (Object)
                settings.superGroupTypes().stream()
                    .map(SuperGroupType::value)
                    .toArray(String[]::new));
      } catch (DataIntegrityViolationException e) {
        if (violates(e, "g_api_key_directory_super_group_type_super_group_type_name_fkey"))
          throw new SuperGroupTypeNotFoundRuntimeException();
        throw e;
      }
    }
    return settings.version() + 1;
  }

  @Override
  public ApiKeyProvisionSettings getProvisionSettings(ApiKeyId id) {
    return db.query(
        """
        SELECT k.provision_settings_version, pt.super_group_type_name, pt.requires_managed
        FROM g_api_key k
        LEFT JOIN g_api_key_provision_super_group_type pt USING (api_key_id)
        WHERE k.api_key_id=?
        ORDER BY pt.super_group_type_name
        """,
        rs -> {
          if (!rs.next()) throw new IllegalStateException("API key not found");
          int version = rs.getInt("provision_settings_version");
          List<ApiKeyProvisionSettings.Row> rows = new ArrayList<>();
          do {
            var name = rs.getString("super_group_type_name");
            if (name != null)
              rows.add(
                  new ApiKeyProvisionSettings.Row(
                      new SuperGroupType(name), rs.getBoolean("requires_managed")));
          } while (rs.next());
          return new ApiKeyProvisionSettings(version, List.copyOf(rows));
        },
        id.value());
  }

  @Override
  public int setProvisionSettings(ApiKeyId id, ApiKeyProvisionSettings settings) {
    int updated =
        db.update(
            """
            UPDATE g_api_key
            SET provision_settings_version = provision_settings_version + 1,
                updated_at = clock_timestamp()
            WHERE api_key_id = ? AND provision_settings_version = ?
            """,
            id.value(),
            settings.version());
    if (updated == 0) throw new StaleDomainObjectException();
    db.update("DELETE FROM g_api_key_provision_super_group_type WHERE api_key_id=?", id.value());
    if (!settings.superGroupTypes().isEmpty()) {
      try {
        db.update(
            """
            INSERT INTO g_api_key_provision_super_group_type(api_key_id,super_group_type_name,requires_managed,created_at)
            SELECT ?,name,managed,now()
            FROM unnest(?::text[], ?::boolean[]) AS chosen(name, managed)
            """,
            id.value(),
            (Object)
                settings.superGroupTypes().stream()
                    .map(row -> row.type().value())
                    .toArray(String[]::new),
            (Object)
                settings.superGroupTypes().stream()
                    .map(ApiKeyProvisionSettings.Row::requiresManaged)
                    .toArray(Boolean[]::new));
      } catch (DataIntegrityViolationException e) {
        if (violates(e, "g_api_key_provision_super_group_type_super_group_type_name_fkey"))
          throw new SuperGroupTypeNotFoundRuntimeException();
        throw e;
      }
    }
    return settings.version() + 1;
  }
}
