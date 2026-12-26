package it.chalmers.gamma.startup;

import static it.chalmers.gamma.testing.Migrations.flyway;
import static it.chalmers.gamma.testing.Migrations.migrateTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

class UpgradeTest {

  @Test
  void twentyYearsOfTheDirectoryAreUnchanged() {
    var db = OldDatabase.with("fixtures/students.sql", "fixtures/directory-history.sql");
    var before = directory(db);
    assertThat(count(db, "g_user")).isEqualTo(10_000);
    assertThat(count(db, "g_membership")).isEqualTo(24_000);

    assertThat(flyway(db).migrate().migrationsExecuted).isPositive();

    assertThat(directory(db)).isEqualTo(before);
    assertThat(count(db, "g_user WHERE session_generation=0")).isEqualTo(10_000);
    assertThat(count(db, "g_directory_assignment")).isEqualTo(24_000);
    assertThat(
            count(
                db, "g_super_group WHERE alumni_of IS NOT NULL OR dismissed_alumni_of IS NOT NULL"))
        .isZero();
  }

  @Test
  void theNextStartHasNothingLeftToDo() {
    var db = OldDatabase.with("upgrade-v18.sql");
    flyway(db).migrate();

    flyway(db).validate();

    assertThat(flyway(db).migrate().migrationsExecuted).isZero();
  }

  @Test
  void onePublicProfilePerAccountWithoutDiscardingAnyStoredAvatar() {
    var db = OldDatabase.with("upgrade-v18.sql");
    db.update(
        """
        INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at,version)
        SELECT user_id, file, created_at, updated_at + interval '1 day', revision
        FROM g_user_avatar_uri CROSS JOIN (VALUES
            ('unknown.png', NULL), ('previous.png', 0), ('Z.png', 1), ('a.png', 1)
        ) AS newer(file,revision)
        """);
    var before = rows(db, "g_user_avatar_uri");

    flyway(db).migrate();

    assertThat(
            db.queryForList("SELECT avatar_uri FROM g_public_profile ORDER BY cid", String.class))
        .containsExactly("Z.png", null);
    assertThat(rows(db, "g_user_avatar_uri")).isEqualTo(before);
    assertThat(count(db, "g_image_reference WHERE image_uri LIKE '%.png'")).isEqualTo(4);
    assertThat(count(db, "g_image_removal")).isZero();
  }

  @Test
  void existingViewsFollowTheCurrentAvatarAndEveryGroupImageStaysReferenced() {
    var db = OldDatabase.with("upgrade-v18.sql");
    migrateTo(db, 28);
    db.execute("CREATE VIEW member_photos AS SELECT cid,avatar_uri FROM g_public_profile");
    db.update(
        """
        INSERT INTO g_user_avatar_uri(user_id,avatar_uri,created_at,updated_at)
        SELECT user_id,'old.png',created_at,updated_at - interval '1 day' FROM g_user_avatar_uri
        """);
    db.update(
        """
        INSERT INTO g_group_images_uri(group_id,avatar_uri,created_at,updated_at)
        SELECT group_id,'previous.png',created_at,updated_at - interval '1 day' FROM g_group_images_uri
        """);
    assertThat(count(db, "member_photos WHERE cid='alice'")).isEqualTo(2);
    var before = rows(db, "g_group_images_uri");

    flyway(db).migrate();

    assertThat(
            db.queryForList("SELECT avatar_uri FROM member_photos WHERE cid='alice'", String.class))
        .containsExactly("student/avatar.jpg");
    assertThat(db.queryForMap("SELECT avatar_uri,banner_uri FROM g_current_group_images"))
        .containsEntry("avatar_uri", null)
        .containsEntry("banner_uri", "board/banner.jpg");
    assertThat(rows(db, "g_group_images_uri")).isEqualTo(before);
    assertThat(db.queryForList("SELECT image_uri FROM g_image_reference", String.class))
        .containsExactlyInAnyOrder(
            "student/avatar.jpg", "old.png", "board/banner.jpg", "previous.png");
    assertThat(count(db, "g_image_removal")).isZero();
  }

  @Test
  void anUpgradeStopsAtTwoAccountsWithTheSameAddressAndChangesNothing() {
    var db = withSameAddresses();
    unownedKey(db);

    assertThatThrownBy(() -> flyway(db).migrate())
        .isInstanceOf(FlywayException.class)
        .hasMessageContaining("case-insensitive email address");

    assertThat(flyway(db).info().current().getVersion().getVersion()).isEqualTo("18");
    assertThat(db.queryForList("SELECT to_regclass('g_notification_outbox')::text", String.class))
        .containsOnlyNulls();
    assertThat(count(db, "g_api_key")).isEqualTo(2);
    assertThat(db.queryForList("SELECT email FROM g_user ORDER BY cid", String.class))
        .containsExactly("alice@example.org", "Alice@Example.org");
  }

  @Test
  void theScriptForTheOperatorFindsTheAccountsWithTheSameAddress() throws IOException {
    var db = withSameAddresses();
    String script =
        new ClassPathResource("check-email-identities.sql")
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(db.queryForObject(script, String.class)).isEqualTo("{alice,bruno}");
    db.update("UPDATE g_user SET email='bruno@example.org' WHERE cid='bruno'");

    assertThat(db.queryForList(script)).isEmpty();
  }

  @Test
  void anUpgradeContinuesWhenTheAddressesAreCorrected() {
    var db = withSameAddresses();
    assertThatThrownBy(() -> flyway(db).migrate()).isInstanceOf(FlywayException.class);
    db.update("UPDATE g_user SET email='bruno@example.org' WHERE cid='bruno'");

    flyway(db).migrate();

    assertThat(db.queryForList("SELECT email FROM g_user ORDER BY cid", String.class))
        .containsExactly("alice@example.org", "bruno@example.org");
  }

  @Test
  void aKeyOfAClientThatIsGoneIsRemovedButNotOneInUse() {
    var db = OldDatabase.with("upgrade-v18.sql");
    unownedKey(db);

    flyway(db).migrate();

    assertThat(db.queryForList("SELECT pretty_name FROM g_api_key", String.class))
        .containsExactly("Demo");
  }

  @Test
  void waysToSignInAreKept() {
    var db = OldDatabase.with("upgrade-v18.sql");
    db.update(
        """
        INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at)
        SELECT user_id,'v1:c3RvcmVk',42,now() FROM g_user WHERE cid='alice'
        """);
    var before = List.of(rows(db, "g_user_totp"), rows(db, "user_credentials"), passwords(db));

    flyway(db).migrate();

    assertThat(List.of(rows(db, "g_user_totp"), rows(db, "user_credentials"), passwords(db)))
        .isEqualTo(before);
  }

  @Test
  void onlyLinksThatStillWorkedAreKept() {
    var db = OldDatabase.with("upgrade-v18.sql");
    db.update(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,locked,sessions_revoked_at,created_at,updated_at)
        VALUES(gen_random_uuid(),'clara','C','Clara','Ceder','clara@example.org','EN',2020,1,false,now(),now(),now())
        """);
    OldDatabase.resetLink(db, "working", "alice");
    OldDatabase.resetLink(db, "of someone locked", "bruno");
    OldDatabase.resetLink(db, "from before a sign out everywhere", "clara");

    flyway(db).migrate();

    assertThat(
            db.queryForList(
                "SELECT u.cid FROM g_password_reset JOIN g_user u USING(user_id)", String.class))
        .containsExactly("alice");
  }

  @Test
  void nothingIsQueuedAndTheOldGrantsAreStillToBeMoved() {
    var db = OldDatabase.with("upgrade-v18.sql");

    flyway(db).migrate();

    assertThat(db.queryForObject("SELECT pending FROM g_oauth_upgrade", Boolean.class)).isTrue();
    for (String queue :
        List.of(
            "g_oauth_authorization",
            "g_notification_outbox",
            "g_session_cleanup",
            "g_image_removal")) {
      assertThat(count(db, queue)).as(queue).isZero();
    }
  }

  private static JdbcTemplate withSameAddresses() {
    var db = OldDatabase.with("upgrade-v18.sql");
    db.update("UPDATE g_user SET email='Alice@Example.org' WHERE cid='bruno'");
    return db;
  }

  private static void unownedKey(JdbcTemplate db) {
    db.update(
        """
        INSERT INTO g_api_key(api_key_id,pretty_name,token,key_type,created_at,updated_at,description)
        VALUES(gen_random_uuid(),'Unowned','{bcrypt}$old','CLIENT',now(),now(),md5('client')::uuid)
        """);
  }

  private static int count(JdbcTemplate db, String table) {
    return db.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  private static String directory(JdbcTemplate db) {
    return Stream.of(
            "g_user",
            "g_user_avatar_uri",
            "g_super_group_type",
            "g_super_group",
            "g_group",
            "g_group_images_uri",
            "g_post",
            "g_text",
            "g_membership")
        .map(table -> table + " " + rows(db, table))
        .collect(Collectors.joining("\n"));
  }

  private static String rows(JdbcTemplate db, String table) {
    String checksum =
        db.queryForObject(
            """
            SELECT md5(jsonb_agg(entry ORDER BY entry)::text) FROM (
              SELECT to_jsonb(t) - ARRAY['session_generation','active_super_group_id','alumni_of','dismissed_alumni_of'] AS entry
              FROM %s t
            ) rows
            """
                .formatted(table),
            String.class);
    assertThat(checksum).as(table).isNotNull();
    return checksum;
  }

  private static String passwords(JdbcTemplate db) {
    return db.queryForObject(
        "SELECT string_agg(password,',' ORDER BY cid) FROM g_user", String.class);
  }
}
