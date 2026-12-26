package it.chalmers.gamma.startup;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Servers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Gamma outside production, with a file of its own that says what to fill an empty database with.
 */
@ExtendWith(OutputCaptureExtension.class)
class MockDataTest extends GammaTest {

  private static final String MOCK =
      """
      {
        "users": [{
          "id": "00000000-0000-4000-8000-000000000001", "cid": "alice", "nick": "Al",
          "firstName": "Alice", "lastName": "Andersson", "acceptanceYear": 2020, "admin": true
        }],
        "posts": [{
          "id": "00000000-0000-4000-8000-000000000002",
          "postName": {"sv": "Ordförande", "en": "Chair"}
        }],
        "superGroups": [
          {
            "id": "00000000-0000-4000-8000-000000000003", "name": "digit", "prettyName": "digIT",
            "type": "COMMITTEE"
          },
          {
            "id": "00000000-0000-4000-8000-000000000004", "name": "didit", "prettyName": "didIT",
            "type": "ALUMNI"
          }
        ],
        "groups": [
          {
            "id": "00000000-0000-4000-8000-000000000005", "name": "digit", "prettyName": "digIT",
            "superGroupId": "00000000-0000-4000-8000-000000000003",
            "members": [{
              "userId": "00000000-0000-4000-8000-000000000001",
              "postId": "00000000-0000-4000-8000-000000000002",
              "unofficialPostName": "root"
            }]
          },
          {
            "id": "00000000-0000-4000-8000-000000000006", "name": "didit", "prettyName": "didIT",
            "superGroupId": "00000000-0000-4000-8000-000000000004", "members": []
          }
        ],
        "clients": [
          {
            "id": "00000000-0000-4000-8000-000000000007",
            "clientId": "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234", "clientSecret": "secret",
            "redirectUrl": "https://example.org/callback", "prettyName": "Calendar",
            "description": {"sv": "Kalender", "en": "A calendar"}, "emailScope": true,
            "apiKey": {"id": "00000000-0000-4000-8000-000000000008", "token": "token"},
            "authorities": [{
              "name": "editor", "userIds": ["00000000-0000-4000-8000-000000000001"]
            }]
          },
          {
            "id": "00000000-0000-4000-8000-000000000009",
            "clientId": "1234ABCDEFGHIJKLMNOPQRSTUVWXYZ", "clientSecret": "secret",
            "redirectUrl": "https://example.org/own", "prettyName": "Own",
            "description": {"sv": "", "en": ""}, "emailScope": false,
            "ownerId": "00000000-0000-4000-8000-000000000001", "authorities": []
          }
        ]
      }
      """;

  @TempDir private Path directory;

  private JdbcTemplate database;

  @BeforeEach
  void anEmptyDatabase() {
    this.database = Servers.emptyDatabase();
  }

  private AnotherGamma start() throws Exception {
    return start(MOCK, "application.production=false");
  }

  private AnotherGamma start(String mock, String... settings) throws Exception {
    var file = Files.writeString(this.directory.resolve("mock.json"), mock);
    var all = new ArrayList<>(List.of(settings));
    all.add("application.admin-setup=true");
    all.add("application.mock-data-resource=" + file.toUri());
    return new AnotherGamma(
        this.database, redis.getConnectionFactory(), all.toArray(String[]::new));
  }

  @Test
  void theDatabaseIsFilledOnceAndTheLogSaysHowToUseIt(CapturedOutput log) throws Exception {
    try (var gamma = start()) {
      var calendar =
          gamma
              .browser()
              .with("Authorization", "pre-shared 00000000-0000-4000-8000-000000000008:token");
      assertThat(calendar.getJson("/api/client/v1/authorities").body()).isEqualTo("[\"editor\"]");
      var key = lastInfoKey(log);
      var other = gamma.browser().with("Authorization", "pre-shared " + key);
      assertThat(other.getJson("/api/info/v1/blob").status()).isEqualTo(200);
    }

    assertThat(log)
        .contains(
            "Admin user created -> cid:admin,password:password1337",
            "Generated the users: alice",
            "Api key of type ACCOUNT_SCAFFOLD has been generated with id: ",
            "Api key of type ALLOW_LIST has been generated with id: ",
            "Add the header: Authorization: pre-shared <ID>:<TOKEN> to start using the APIs",
            "Client Calendar has been created with client id: ABCDEFGHIJKLMNOPQRSTUVWXYZ1234,"
                + " client secret: secret and redirect url: https://example.org/callback",
            "Client Calendar has the client api key with id: 00000000-0000-4000-8000-000000000008"
                + " and token: token",
            "Client Own has been created with client id: ")
        .doesNotContain("Client Own has the client api key");
    assertThat(texts("SELECT cid FROM g_user ORDER BY cid")).containsExactly("admin", "alice");
    assertThat(texts("SELECT cid FROM g_admin_user JOIN g_user USING(user_id)"))
        .containsExactly("admin");
    var yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
    assertThat(texts("SELECT e_name FROM g_group ORDER BY e_name"))
        .containsExactly(
            "didit" + yesterday.minusDays(365).getYear(), "digit" + yesterday.getYear());
    assertThat(texts("SELECT unofficial_post_name FROM g_membership")).containsExactly("root");
    assertThat(texts("SELECT scope FROM g_client_scope ORDER BY scope"))
        .containsExactly("EMAIL", "PROFILE", "PROFILE");
    assertThat(texts("SELECT pretty_name FROM g_api_key ORDER BY pretty_name"))
        .containsExactlyInAnyOrder(
            "Calendar", "account_scaffold-mock", "allow_list-mock", "info-mock");
    assertThat(
            texts("SELECT cid FROM g_client JOIN g_user ON user_id=created_by WHERE NOT official"))
        .containsExactly("alice");

    var before = everything();
    start().close();
    assertThat(everything()).isEqualTo(before);
    assertThat(log).doesNotContain("Gamma runs without some of what it creates when it starts");
  }

  @Test
  void productionIsFilledWhenItIsToldTo() throws Exception {
    start(MOCK, "application.production=true", "application.mocking=true").close();

    assertThat(texts("SELECT pretty_name FROM g_client ORDER BY pretty_name"))
        .containsExactly("Calendar", "Own");
  }

  @Test
  void aGroupThatCannotBeMadeDoesNotStopGamma(CapturedOutput log) throws Exception {
    var withoutPosts = MOCK.replaceFirst("(?s)\"posts\": \\[.*?\\]", "\"posts\": []");

    try (var gamma = start(withoutPosts, "application.production=false")) {
      assertThat(gamma.browser().get("/login").status()).isEqualTo(200);
    }

    assertThat(texts("SELECT cid FROM g_user ORDER BY cid")).containsExactly("admin", "alice");
    assertThat(log).contains("Gamma runs without some of what it creates when it starts");
  }

  @Test
  void withoutTheFileThereAreStillAnAdminAndApiKeys() throws Exception {
    try (var gamma =
        new AnotherGamma(
            this.database,
            redis.getConnectionFactory(),
            "application.production=false",
            "application.admin-setup=true",
            "application.mock-data-resource=file:/does/not/exist.json")) {
      assertThat(gamma.browser().get("/login").status()).isEqualTo(200);
    }

    assertThat(texts("SELECT cid FROM g_user")).containsExactly("admin");
    assertThat(texts("SELECT key_type FROM g_api_key"))
        .containsExactlyInAnyOrder("ACCOUNT_SCAFFOLD", "INFO", "ALLOW_LIST");
    assertThat(texts("SELECT pretty_name FROM g_client")).isEmpty();
  }

  /** The shared Gamma of the other tests may have logged one before. */
  private static String lastInfoKey(CapturedOutput log) {
    return Pattern.compile("type INFO has been generated with id: (\\S+) and code: (\\w+)")
        .matcher(log)
        .results()
        .map(key -> key.group(1) + ":" + key.group(2))
        .reduce((earlier, later) -> later)
        .orElseThrow();
  }

  private String everything() {
    return String.join(
        "\n",
        texts(
            """
            SELECT table_name||coalesce((xpath('/table/row',
                     query_to_xml('SELECT * FROM '||table_name||' ORDER BY 1,2',true,false,'')))::text,'')
            FROM information_schema.tables
            WHERE table_schema='public' AND table_type='BASE TABLE'
              AND table_name NOT IN ('flyway_schema_history')
            ORDER BY table_name
            """));
  }

  private List<String> texts(String sql) {
    return this.database.queryForList(sql, String.class);
  }
}
