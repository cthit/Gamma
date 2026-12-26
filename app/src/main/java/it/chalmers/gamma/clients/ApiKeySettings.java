package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.groups.SuperGroupTypes;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Which types of super groups a key may read. Only some types of keys have such settings. */
@Service
class ApiKeySettings {

  /** The version tells whether someone changed the settings since a page loaded them. */
  record Settings(int version, List<ReadableType> superGroupTypes) {}

  /**
   * A type of super group that the key may read.
   *
   * @param requiresManaged whether its members need managed accounts, for an account scaffold key
   */
  record ReadableType(String name, boolean requiresManaged) {}

  private record Stored(UUID id, int version) {}

  private final Db db;

  ApiKeySettings(Db db) {
    this.db = db;
  }

  static boolean has(ApiKeyType type) {
    return type == ApiKeyType.INFO || type == ApiKeyType.ACCOUNT_SCAFFOLD;
  }

  void addEmpty(ApiKeyId key) {
    this.db.update(
        """
        INSERT INTO g_api_key_settings(settings_id,api_key_id,version,created_at,updated_at)
        VALUES(?,?,0,now(),now())
        """,
        UUID.randomUUID(),
        key);
  }

  Settings get(ApiKeyId key) {
    var stored =
        this.db.get(
            "SELECT settings_id,version FROM g_api_key_settings WHERE api_key_id=?",
            row -> new Stored(row.uuid("settings_id"), row.number("version")),
            key);
    var types =
        this.db.list(
            """
            SELECT t.super_group_type_name,m.settings_id IS NOT NULL AS managed
            FROM g_api_key_to_super_group_type t
            LEFT JOIN g_api_key_account_scaffold_requires_managed m
                   USING(settings_id,super_group_type_name)
            WHERE t.settings_id=?
            """,
            row -> new ReadableType(row.text("super_group_type_name"), row.is("managed")),
            stored.id());
    return new Settings(stored.version(), types);
  }

  /** Returns them with their new version, so that the page can go on from there. */
  @Transactional
  public Settings replace(ApiKeyId key, Settings edited) {
    var types = edited.superGroupTypes();
    if (!types.stream().allMatch(type -> SuperGroupTypes.NAME.problemWith(type.name()) == null)) {
      throw noSuchType();
    }
    var settings =
        this.db
            .find(
                """
                UPDATE g_api_key_settings SET version=coalesce(version,0)+1,
                       updated_at=clock_timestamp()
                WHERE api_key_id=? AND coalesce(version,0)=? RETURNING settings_id
                """,
                row -> row.uuid("settings_id"),
                key,
                edited.version())
            .orElseThrow(Refusal::changed);
    this.db.update("DELETE FROM g_api_key_to_super_group_type WHERE settings_id=?", settings);
    try {
      this.db.update(
          """
          INSERT INTO g_api_key_to_super_group_type(settings_id,super_group_type_name,created_at)
          SELECT ?,name,now() FROM unnest(?::text[]) AS chosen(name)
          """,
          settings,
          types.stream().map(ReadableType::name).toList());
    } catch (DataIntegrityViolationException e) {
      if (Db.violates(e, "g_api_key_to_super_group_type_super_group_type_name_fkey")) {
        throw noSuchType();
      }
      throw e;
    }
    this.db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed(
          settings_id,super_group_type_name,created_at)
        SELECT ?,name,now() FROM unnest(?::text[]) AS managed(name)
        """,
        settings,
        types.stream().filter(ReadableType::requiresManaged).map(ReadableType::name).toList());
    return new Settings(edited.version() + 1, types);
  }

  private static Refusal noSuchType() {
    return Refusal.field("superGroupTypes", "A chosen super group type does not exist.");
  }
}
