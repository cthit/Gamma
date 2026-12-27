package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class DatabaseOwnershipTest extends PostgresTest {
  private static final Map<String, Set<String>> TABLES =
      Map.of(
          "identity",
              Set.of(
                  "g_user",
                  "user_entities",
                  "user_credentials",
                  "g_user_avatar_uri",
                  "g_user_activation",
                  "g_session_cleanup",
                  "g_user_totp",
                  "g_user_recovery_key",
                  "g_allow_list",
                  "g_admin_recovery",
                  "g_admin_user",
                  "g_gdpr_trained",
                  "g_email_change",
                  "g_password_reset"),
          "directory",
              Set.of(
                  "g_group",
                  "g_membership",
                  "g_group_images_uri",
                  "g_super_group",
                  "g_super_group_type",
                  "g_post"),
          "oauth-clients",
              Set.of(
                  "g_client",
                  "g_client_scope",
                  "g_oauth_authorization",
                  "g_oauth_upgrade",
                  "g_client_api_key",
                  "g_client_authority",
                  "g_client_authority_user",
                  "g_client_authority_super_group",
                  "g_client_authority_super_group_post",
                  "g_client_restriction",
                  "g_client_restriction_super_group",
                  "g_api_key",
                  "g_api_key_scope",
                  "g_api_key_directory_super_group_type",
                  "g_api_key_provision_super_group_type"),
          "consent", Set.of("g_user_approval", "g_withdrawn_client_contact"),
          "data-deletion", Set.of("g_data_deletion_recipient", "g_data_deletion_request"),
          "jdbc", Set.of("g_text", "g_application_secret", "g_notification_outbox"),
          "app", Set.of("g_image_removal"));

  private static final Map<String, Set<String>> READERS =
      Map.ofEntries(
          Map.entry(
              "g_public_profile",
              Set.of("identity", "directory", "consent", "oauth-clients", "data-deletion")),
          Map.entry("g_client_owner_contact", Set.of("oauth-clients", "data-deletion")),
          Map.entry("g_client_consent", Set.of("consent")),
          Map.entry("g_client_summary", Set.of("consent", "data-deletion")),
          Map.entry("g_consent_contact", Set.of("data-deletion", "oauth-clients")),
          Map.entry("g_key_directory_super_group_type", Set.of("directory")),
          Map.entry("g_key_provision_super_group_type", Set.of("identity")),
          Map.entry("g_key_explicit_super_group_type", Set.of("directory")),
          Map.entry("g_directory_assignment", Set.of("identity", "oauth-clients")),
          Map.entry("g_directory_term", Set.of("identity")),
          Map.entry("g_client_group_usage", Set.of("directory")),
          Map.entry("g_image_reference", Set.of("app")),
          Map.entry("g_alumni_suggestion", Set.of("directory")),
          Map.entry("g_passkey_holder", Set.of("identity")),
          Map.entry("g_text", Set.of("directory", "oauth-clients")));

  private static final Pattern NAME =
      Pattern.compile("(?i)\\b(?:g_\\w+|user_entities|user_credentials)\\b");
  private static final Pattern WRITE =
      Pattern.compile(
          "(?i)\\b(?:insert\\s+into|merge\\s+into|update|delete\\s+from|truncate(?:\\s+table)?)\\s+(?:only\\s+)?(?:public\\.)?(\"?\\w+)");
  private static final Map<String, String> OWNERS = new HashMap<>();

  static {
    TABLES.forEach((module, tables) ->
        tables.forEach(
            table -> assertNull(OWNERS.put(table, module), () -> "Multiple owners for " + table)));
  }

  @Test
  void everyMigratedTableHasOneOwnerAndEveryViewNamesItsReaders() {
    var tables = relations("BASE TABLE");
    tables.remove("flyway_schema_history");
    assertEquals(tables, OWNERS.keySet());
    var views = new HashSet<>(READERS.keySet());
    views.removeAll(OWNERS.keySet());
    assertEquals(relations("VIEW"), views);
  }

  private Set<String> relations(String type) {
    return new HashSet<>(
        db.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema=current_schema() AND table_type=?",
            String.class,
            type));
  }

  @Test
  void crossModuleForeignKeysAndTheirDeleteRulesAreExplicit() {
    var references =
        db.query(
            """
            SELECT child.relname AS child, parent.relname AS parent, pg_get_constraintdef(fk.oid) AS definition
            FROM pg_constraint fk
            JOIN pg_class child ON child.oid=fk.conrelid
            JOIN pg_class parent ON parent.oid=fk.confrelid
            WHERE fk.contype='f' AND child.relnamespace=current_schema()::regnamespace
            """,
            (row, n) ->
                new ForeignKey(
                    row.getString("child"), row.getString("parent"), row.getString("definition")));
    var actual =
        references.stream()
            .filter(fk -> crossesBoundary(fk.from(), fk.to()))
            .map(reference -> reference.from() + " " + reference.definition())
            .sorted()
            .toList();
    assertEquals(
        List.of(
            "g_api_key FOREIGN KEY (description) REFERENCES g_text(text_id) ON DELETE CASCADE",
            "g_api_key_directory_super_group_type FOREIGN KEY (super_group_type_name) REFERENCES g_super_group_type(super_group_type_name)",
            "g_api_key_provision_super_group_type FOREIGN KEY (super_group_type_name) REFERENCES g_super_group_type(super_group_type_name)",
            "g_client FOREIGN KEY (created_by) REFERENCES g_user(user_id) ON DELETE CASCADE",
            "g_client FOREIGN KEY (description) REFERENCES g_text(text_id) ON DELETE CASCADE",
            "g_client_authority_super_group FOREIGN KEY (super_group_id) REFERENCES g_super_group(super_group_id)",
            "g_client_authority_super_group_post FOREIGN KEY (post_id) REFERENCES g_post(post_id) ON DELETE CASCADE",
            "g_client_authority_super_group_post FOREIGN KEY (super_group_id) REFERENCES g_super_group(super_group_id) ON DELETE CASCADE",
            "g_client_authority_user FOREIGN KEY (user_id) REFERENCES g_user(user_id) ON DELETE CASCADE",
            "g_client_restriction_super_group FOREIGN KEY (super_group_id) REFERENCES g_super_group(super_group_id) ON DELETE CASCADE",
            "g_data_deletion_request FOREIGN KEY (cleared_by) REFERENCES g_user(user_id) ON DELETE SET NULL",
            "g_membership FOREIGN KEY (user_id) REFERENCES g_user(user_id) ON DELETE CASCADE",
            "g_oauth_authorization FOREIGN KEY (user_id) REFERENCES g_user(user_id) ON DELETE CASCADE",
            "g_post FOREIGN KEY (post_name) REFERENCES g_text(text_id) ON DELETE CASCADE",
            "g_super_group FOREIGN KEY (description) REFERENCES g_text(text_id) ON DELETE CASCADE",
            "g_user_approval FOREIGN KEY (client_uid) REFERENCES g_client(client_uid) ON DELETE CASCADE",
            "g_user_approval FOREIGN KEY (user_id) REFERENCES g_user(user_id) ON DELETE CASCADE",
            "g_withdrawn_client_contact FOREIGN KEY (client_uid) REFERENCES g_client(client_uid) ON DELETE CASCADE",
            "g_withdrawn_client_contact FOREIGN KEY (user_id) REFERENCES g_user(user_id) ON DELETE CASCADE"),
        actual);
  }

  private record ForeignKey(String from, String to, String definition) {}

  private static boolean crossesBoundary(String from, String to) {
    assertTrue(OWNERS.containsKey(from), from);
    assertTrue(OWNERS.containsKey(to), to);
    return !OWNERS.get(from).equals(OWNERS.get(to));
  }

  @Test
  void triggerWritesAcrossModuleBoundariesAreExplicit() {
    var writes = new TreeSet<String>();
    db.query(
        """
        SELECT source.relname,t.tgname,t.tgenabled,pg_get_functiondef(t.tgfoid) AS body
        FROM pg_trigger t JOIN pg_class source ON source.oid=t.tgrelid
        WHERE NOT t.tgisinternal AND source.relnamespace=current_schema()::regnamespace
        """,
        row -> {
          String source = row.getString("relname");
          String name = row.getString("tgname");
          String body = row.getString("body");
          assertEquals("O", row.getString("tgenabled"), name);
          assertFalse(Pattern.compile("(?i)\\bexecute\\b").matcher(body).find(), name);
          var changes = WRITE.matcher(body.toLowerCase(Locale.ROOT));
          while (changes.find()) {
            String target = changes.group(1).replace("\"", "");
            if (NAME.matcher(target).matches() && crossesBoundary(source, target)) {
              writes.add(source + "." + name + " -> " + target);
            }
          }
        });
    assertEquals(
        Set.of(
            "g_api_key.delete_key_description -> g_text",
            "g_client.delete_client_description -> g_text",
            "g_group_images_uri.queue_removed_group_images -> g_image_removal",
            "g_post.delete_post_name -> g_text",
            "g_super_group.delete_super_group_description -> g_text",
            "g_user_avatar_uri.queue_removed_avatar -> g_image_removal"),
        writes);
  }

  @Test
  void sharedProfileContractsNeverExposeSecretsOrPrivateEmail() {
    assertEquals(
        Set.of(
            "user_id",
            "first_name",
            "last_name",
            "cid",
            "nick",
            "avatar_uri",
            "acceptance_year",
            "locked"),
        columns("g_public_profile"));
    assertEquals(
        Set.of("client_uid", "pretty_name", "description", "created_by", "official"),
        columns("g_client_summary"));
    assertEquals(Set.of("client_uid", "scopes", "owner_locked"), columns("g_client_consent"));
    assertEquals(Set.of("name"), columns("g_passkey_holder"));
    var id = client("Member app", user);
    client("Official app", null);
    assertEquals(
        List.of(id.value()),
        db.queryForList("SELECT client_uid FROM g_client_owner_contact", UUID.class));
  }

  private Set<String> columns(String view) {
    return new HashSet<>(
        db.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema=current_schema() AND table_name=?",
            String.class,
            view));
  }

  @Test
  void productionSqlOnlyUsesOwnedTablesAndPublishedReadModels() throws Exception {
    var violations = new ArrayList<String>();
    var checked = new HashSet<String>();
    for (String root : System.getProperty("gamma.production.sources").split(File.pathSeparator)) {
      var path = Path.of(root);
      String module = path.getParent().getParent().getParent().getFileName().toString();
      try (var sources = Files.walk(path)) {
        for (var source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
          checked.add(module);
          for (var relation : violations(module, Files.readString(source))) {
            violations.add(module + "/" + source.getFileName() + " -> " + relation);
          }
        }
      }
    }
    assertTrue(checked.containsAll(TABLES.keySet()));
    assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
  }

  private static Set<String> violations(String module, String sql) {
    var denied = new HashSet<String>();
    var names = NAME.matcher(sql.toLowerCase(Locale.ROOT));
    while (names.find()) {
      String name = names.group();
      if ((OWNERS.containsKey(name) || READERS.containsKey(name))
          && !module.equals(OWNERS.get(name))
          && !READERS.getOrDefault(name, Set.of()).contains(module)) denied.add(name);
    }
    var writes = WRITE.matcher(sql.toLowerCase(Locale.ROOT));
    while (writes.find()) {
      String name = writes.group(1).replace("\"", "");
      if (NAME.matcher(name).matches() && !module.equals(OWNERS.get(name))) denied.add(name);
    }
    return denied;
  }

  @Test
  void crossModuleReadsAndWritesCannotBypassTheContract() {
    assertEquals(Set.of("g_user"), violations("directory", "SELECT email FROM g_user"));
    assertEquals(
        Set.of("g_client_owner_contact"),
        violations("directory", "SELECT email FROM g_client_owner_contact"));
    assertTrue(violations("directory", "SELECT nick FROM g_public_profile").isEmpty());
    assertEquals(
        Set.of("g_public_profile"), violations("directory", "DELETE FROM public.g_public_profile"));
    assertEquals(Set.of("g_text"), violations("directory", "UPDATE g_text SET sv=?"));
  }
}
