package it.chalmers.gamma.testing;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import it.chalmers.gamma.GammaApplication;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import org.apache.commons.codec.binary.Base32;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = {GammaApplication.class, GammaTest.JobsRunOnRequest.class})
public abstract class GammaTest {

  public enum Factor {
    PASSWORD(FactorGrantedAuthority.PASSWORD_AUTHORITY),
    TOTP("FACTOR_TOTP"),
    EMAIL("FACTOR_EMAIL"),
    PASSKEY(FactorGrantedAuthority.WEBAUTHN_AUTHORITY);

    private final String authority;

    Factor(String authority) {
      this.authority = authority;
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class JobsRunOnRequest {
    @Bean
    static BeanDefinitionRegistryPostProcessor noScheduledJobs() {
      return registry ->
          registry.removeBeanDefinition(
              TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME);
    }
  }

  @DynamicPropertySource
  static void servers(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", Servers.POSTGRES::getJdbcUrl);
    properties.add("spring.datasource.username", Servers.POSTGRES::getUsername);
    properties.add("spring.datasource.password", Servers.POSTGRES::getPassword);
    properties.add("spring.data.redis.host", Servers.REDIS::getHost);
    properties.add("spring.data.redis.port", () -> Servers.REDIS.getMappedPort(6379));
    properties.add("application.base-url", () -> Browser.ORIGIN);
    properties.add("application.gotify.url", Servers.MAIL::url);
    properties.add("application.files.path", () -> Servers.UPLOADS + "/");
    properties.add("application.production", () -> "false");
    properties.add("application.admin-setup", () -> "false");
    properties.add("application.shortest-secret-answer", SHORTEST_SECRET_ANSWER::toString);
    properties.add("gamma.dev-services.enabled", () -> "false");
  }

  private static final JsonMapper JSON = JsonMapper.builder().build();

  static {
    TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
  }

  protected static final Duration SHORTEST_SECRET_ANSWER = Duration.ofMillis(100);

  @Autowired private ApplicationContext context;
  @Autowired private DataSource source;
  @Autowired private RedisConnectionFactory redisConnections;
  @Autowired private SessionRepository<? extends Session> sessions;

  protected JdbcTemplate db;

  protected StringRedisTemplate redis;

  protected Given given;

  protected Jobs jobs;

  protected final Mailbox mailServer = Servers.MAIL;

  protected final Path uploads = Servers.UPLOADS;

  @BeforeEach
  final void startEmpty() {
    this.db = new JdbcTemplate(this.source);
    this.redis = new StringRedisTemplate(this.redisConnections);
    this.given = new Given(this.db);
    this.jobs = new Jobs(this.context);
    Servers.MAIL.clear();
    Servers.emptyUploads();
    this.db.execute("TRUNCATE " + String.join(",", tables()));
    try (var connection = this.redisConnections.getConnection()) {
      connection.serverCommands().flushDb();
    }
  }

  @AfterEach
  final void nothingGoesOnInTheBackground() {
    Background.awaitAll();
  }

  protected final Browser browser() {
    return new Browser(
        Integer.parseInt(this.context.getEnvironment().getProperty("local.server.port")));
  }

  protected final Browser with(Given.ApiKey key) {
    return browser().with("Authorization", key.authorization());
  }

  protected final Browser signIn(Person person) {
    return signIn(person, Duration.ZERO);
  }

  protected final Browser signedInEarlier(Person person) {
    return signIn(person, Duration.ofHours(1));
  }

  protected final Browser signIn(Person person, Duration ago) {
    return signIn(person, ago, needed(person));
  }

  protected final Browser signIn(Person person, Duration ago, Factor... factors) {
    var issued = Instant.now().minus(ago);
    var authorities = new ArrayList<GrantedAuthority>();
    for (Factor factor : factors) {
      authorities.add(
          FactorGrantedAuthority.withAuthority(factor.authority).issuedAt(issued).build());
    }
    authorities.add(
        new SimpleGrantedAuthority(
            "SESSION_GENERATION_"
                + this.db.queryForObject(
                    "SELECT session_generation FROM g_user WHERE user_id=?",
                    Long.class,
                    person.uuid())));
    var user = User.withUsername(person.id()).password("").authorities(authorities).build();
    return browser()
        .useSession(
            store(UsernamePasswordAuthenticationToken.authenticated(user, null, authorities)));
  }

  private String store(Authentication authentication) {
    return store(this.sessions, authentication);
  }

  private static <S extends Session> String store(
      SessionRepository<S> sessions, Authentication authentication) {
    var session = sessions.createSession();
    session.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
        new SecurityContextImpl(authentication));
    sessions.save(session);
    return session.getId();
  }

  private Factor[] needed(Person person) {
    return this.db.queryForObject(
        """
        SELECT u.password IS NULL OR EXISTS(SELECT 1 FROM g_admin_user a WHERE a.user_id=u.user_id) AS passkey,
               EXISTS(SELECT 1 FROM g_user_totp t WHERE t.user_id=u.user_id) AS totp
        FROM g_user u WHERE u.user_id=?
        """,
        (row, n) -> {
          if (row.getBoolean("passkey")) return new Factor[] {Factor.PASSKEY};
          return row.getBoolean("totp")
              ? new Factor[] {Factor.PASSWORD, Factor.TOTP}
              : new Factor[] {Factor.PASSWORD, Factor.EMAIL};
        },
        person.uuid());
  }

  protected static Refused refused(Runnable call) {
    try {
      call.run();
    } catch (Refused refused) {
      return refused;
    }
    throw new AssertionError("The call was not refused");
  }

  protected final List<Mailbox.Mail> mailTo(String email) {
    this.jobs.deliverMail();
    return this.mailServer.sent().stream().filter(mail -> mail.to().equals(email)).toList();
  }

  protected final Mailbox.Mail lastMailTo(String email) {
    var mail = mailTo(email);
    if (mail.isEmpty()) throw new AssertionError("No mail was sent to " + email);
    return mail.getLast();
  }

  protected static String totp(String secret) {
    return totp(secret, Instant.now());
  }

  protected static String totp(String secret, Instant at) {
    try {
      return new TimeBasedOneTimePasswordGenerator()
          .generateOneTimePasswordString(
              new SecretKeySpec(new Base32().decode(secret), "HmacSHA1"), at);
    } catch (java.security.InvalidKeyException error) {
      throw new IllegalStateException(error);
    }
  }

  protected final int waitingMail() {
    return count("g_notification_outbox WHERE payload IS NOT NULL");
  }

  protected final boolean passwordWorks(String cidOrEmail, String password) {
    String next = browser().enterPassword(cidOrEmail, password).path();
    return switch (next) {
      case "/" -> true;
      case "/login?error" -> false;
      default -> throw new AssertionError("Neither accepted nor wrong: " + next);
    };
  }

  protected final HeldLock hold(String sql, Object... parameters) {
    PreparedStatementCallback<Boolean> run =
        statement -> {
          for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
          return statement.execute();
        };
    return hold(other -> other.execute(sql, run));
  }

  protected final HeldLock hold(Consumer<JdbcTemplate> work) {
    return new HeldLock(this.source, work);
  }

  protected final HeldLock holdAdminChanges() {
    return hold("SELECT pg_advisory_xact_lock(7102463)");
  }

  protected final HeldLock holdGdprTrainingChanges() {
    return hold("SELECT pg_advisory_xact_lock(7102464)");
  }

  protected final HeldLock hold(Person person) {
    return hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", person.uuid());
  }

  protected final HeldLock holdTable(String table) {
    return hold("LOCK TABLE " + table + " IN ACCESS EXCLUSIVE MODE");
  }

  protected static <T> Background<T> inBackground(Callable<T> call) {
    return Background.start(call);
  }

  protected static Background<Object> inBackground(Runnable call) {
    return Background.start(Executors.callable(call));
  }

  protected final BrokenTable failing(String statement) {
    return new BrokenTable(this.db, statement);
  }

  protected final int count(String rows, Object... parameters) {
    return this.db.queryForObject("SELECT count(*) FROM " + rows, Integer.class, parameters);
  }

  protected final Map<String, String> everythingStored() {
    String rowsOfEachTable =
        tables().stream()
            .map(table ->
                "SELECT '%1$s',(SELECT coalesce(json_agg(r ORDER BY r::text)::text,'') FROM %1$s r)"
                    .formatted(table))
            .collect(Collectors.joining(" UNION ALL "));
    var rows = new TreeMap<String, String>();
    this.db.query(
        rowsOfEachTable,
        row -> {
          rows.put(row.getString(1), row.getString(2));
        });
    return rows;
  }

  protected final Set<String> tablesWith(String text) {
    return everythingStored().entrySet().stream()
        .filter(table -> table.getValue().contains(text))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  private List<String> tables() {
    return this.db.queryForList(
        """
        SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public'
        AND tablename NOT IN ('flyway_schema_history','g_application_secret')
        """,
        String.class);
  }

  protected static String json(String readable, Object... values) {
    return JSON.writeValueAsString(JSON.readTree(readable.formatted(values)));
  }

  protected static List<String> values(String json, String property) {
    return Pattern.compile("\"" + property + "\":\"?([^\",}]*)")
        .matcher(json)
        .results()
        .map(match -> match.group(1))
        .toList();
  }

  protected final <T> T withinQueries(int budget, Supplier<T> action) {
    this.db.execute("CREATE SCHEMA IF NOT EXISTS measurements");
    this.db.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements WITH SCHEMA measurements");
    this.db.execute("SELECT measurements.pg_stat_statements_reset()");
    var result = action.get();
    var statements =
        this.db.query(
            """
            SELECT calls, query FROM measurements.pg_stat_statements
            WHERE dbid = (SELECT oid FROM pg_database WHERE datname=current_database())
              AND query ~* '^[[:space:]]*(select|with|insert|update|delete|merge)[[:space:]]'
              AND query NOT LIKE '%measurements.pg_stat_statements%'
            ORDER BY calls DESC
            """,
            (row, n) -> new Statement(row.getLong(1), row.getString(2)));
    long executed = statements.stream().mapToLong(Statement::calls).sum();
    if (executed == 0 || executed > budget) {
      throw new AssertionError(
          "Expected 1 to " + budget + " queries, got " + executed + " " + statements);
    }
    return result;
  }

  protected final void withinQueries(int budget, Runnable action) {
    withinQueries(
        budget,
        () -> {
          action.run();
          return null;
        });
  }

  private record Statement(long calls, String sql) {}
}
