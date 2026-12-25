package it.chalmers.gamma.testing;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import it.chalmers.gamma.GammaApplication;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import org.apache.commons.codec.binary.Base32;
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

/**
 * The whole of Gamma, running, for tests of what it does. All tests share one running Gamma, which
 * starts once, and each test begins with an empty database, an empty Redis and no mail.
 *
 * <pre>{@code
 * class PostsTest extends GammaTest {
 *   @Test
 *   void onlyAdminsCreatePosts() {
 *     var posts = signIn(given.member("alice")).rpc(PostServiceRpc.class);
 *     var refused = refused(() -> posts.createPost(CreatePostRequest.getDefaultInstance()));
 *     assertThat(refused.code()).isEqualTo("permission_denied");
 *   }
 * }
 * }</pre>
 *
 * Tests see Gamma from the outside: they call RPCs, pages and the API, and look in the database.
 * They do not use Gamma's own classes, so they keep working when the code behind the calls changes.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = {GammaApplication.class, GammaTest.JobsRunOnRequest.class})
public abstract class GammaTest {

  /** What someone has shown when signing in. */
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
    properties.add("gamma.dev-services.enabled", () -> "false");
  }

  static {
    TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
  }

  private static final Executor BACKGROUND = Executors.newVirtualThreadPerTaskExecutor();

  @Autowired private ApplicationContext context;
  @Autowired private DataSource source;
  @Autowired private RedisConnectionFactory redisConnections;
  @Autowired private SessionRepository<? extends Session> sessions;

  /** For looking at what was stored, and for making things old or broken. */
  protected JdbcTemplate db;

  protected StringRedisTemplate redis;

  /** Fills the database with the starting point of a test. */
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
    String tables =
        this.db
            .queryForList(
                """
                SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public'
                AND tablename NOT IN ('flyway_schema_history','g_application_secret')
                """,
                String.class)
            .stream()
            .collect(Collectors.joining(","));
    this.db.execute("TRUNCATE " + tables);
    try (var connection = this.redisConnections.getConnection()) {
      connection.serverCommands().flushDb();
    }
    Servers.MAIL.clear();
  }

  /** A browser nobody has signed in with. */
  protected final Browser browser() {
    return new Browser(
        Integer.parseInt(this.context.getEnvironment().getProperty("local.server.port")));
  }

  /** A program that calls {@code /api} with a key. */
  protected final Browser with(Given.ApiKey key) {
    return browser().with("Authorization", key.authorization());
  }

  /** A browser where the person signed in just now, with what their account asks for. */
  protected final Browser signIn(Person person) {
    return signIn(person, Duration.ZERO);
  }

  /** Signed in, but so long ago that sensitive pages ask for it again. */
  protected final Browser signedInEarlier(Person person) {
    return signIn(person, Duration.ofHours(1));
  }

  protected final Browser signIn(Person person, Duration ago) {
    return signIn(person, ago, needed(person));
  }

  /**
   * Stores the session that signing in with these factors gives. Tests of the sign-in itself use
   * the real forms instead.
   */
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

  /** The answer to a call that Gamma has to refuse. */
  protected static Refused refused(Runnable call) {
    try {
      call.run();
    } catch (Refused refused) {
      return refused;
    }
    throw new AssertionError("The call was not refused");
  }

  /** All mail to an address, oldest first. */
  protected final List<Mailbox.Mail> mailTo(String email) {
    this.jobs.deliverMail();
    return this.mailServer.sent().stream().filter(mail -> mail.to().equals(email)).toList();
  }

  protected final Mailbox.Mail lastMailTo(String email) {
    var mail = mailTo(email);
    if (mail.isEmpty()) throw new AssertionError("No mail was sent to " + email);
    return mail.getLast();
  }

  /** The code an authenticator app shows now for a secret in base 32. */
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

  /** Locks rows, or takes an advisory lock, from another transaction. */
  protected final HeldLock hold(String sql, Object... parameters) {
    return new HeldLock(this.source, sql, parameters);
  }

  /** Runs a call at the same time as the rest of the test. */
  protected static <T> Background<T> inBackground(Callable<T> call) {
    return new Background<>(
        CompletableFuture.supplyAsync(
            () -> {
              try {
                return call.call();
              } catch (Refused refused) {
                throw refused;
              } catch (Exception error) {
                throw new CompletionException(error);
              }
            },
            BACKGROUND));
  }

  /** A call in the background. {@link #answer} throws what the call threw. */
  public record Background<T>(CompletableFuture<T> future) {
    public T answer() {
      try {
        return this.future.orTimeout(30, TimeUnit.SECONDS).join();
      } catch (CompletionException error) {
        if (error.getCause() instanceof RuntimeException cause) throw cause;
        throw error;
      }
    }

    public boolean isDone() {
      return this.future.isDone();
    }
  }

  /**
   * Fails when the action needs more SQL statements than this. One row more must not mean one query
   * more. Looking up the session and the account takes some of the budget.
   */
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

  private record Statement(long calls, String sql) {}

  /** A bean of the running Gamma, for the few things that cannot be reached from the outside. */
  protected final <T> T bean(Class<T> type) {
    return this.context.getBean(type);
  }
}
