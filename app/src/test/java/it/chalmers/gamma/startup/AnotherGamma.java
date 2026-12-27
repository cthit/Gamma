package it.chalmers.gamma.startup;

import it.chalmers.gamma.GammaApplication;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Mailbox;
import it.chalmers.gamma.testing.Servers;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

final class AnotherGamma implements AutoCloseable {

  private static final class NoTests extends TypeExcludeFilter {
    @Override
    public boolean match(MetadataReader type, MetadataReaderFactory factory) throws IOException {
      return type.getResource().getURI().toString().contains("/java/test/");
    }
  }

  private final ConfigurableApplicationContext running;
  private final Mailbox mailServer = new Mailbox();
  private final Map<String, Consumer<String>> receivers = new ConcurrentHashMap<>();

  AnotherGamma(JdbcTemplate db, RedisConnectionFactory redis, String... settings)
      throws IOException {
    try {
      this.running = start(db, redis, settings);
    } catch (IOException | RuntimeException | Error failure) {
      this.mailServer.close();
      throw failure;
    }
  }

  private ConfigurableApplicationContext start(
      JdbcTemplate db, RedisConnectionFactory redis, String[] settings) throws IOException {
    this.mailServer.answers(request -> {
      this.receivers.getOrDefault(request.to(), body -> {}).accept(request.text("body"));
      return 204;
    });
    var database = (DriverManagerDataSource) db.getDataSource();
    var sessions = (LettuceConnectionFactory) redis;
    var directory = Servers.newServerDirectory();
    var arguments =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--server.tomcat.basedir=" + directory.resolve("tomcat"),
                "--spring.datasource.url=" + database.getUrl(),
                "--spring.datasource.username=" + database.getUsername(),
                "--spring.datasource.password=" + database.getPassword(),
                "--spring.data.redis.host=" + sessions.getHostName(),
                "--spring.data.redis.port=" + sessions.getPort(),
                "--spring.data.redis.database=1",
                "--application.base-url=" + Browser.ORIGIN,
                "--application.files.path=" + directory.resolve("uploads") + "/",
                "--application.gotify.url=" + this.mailServer.url(),
                "--gamma.dev-services.enabled=false"));
    for (String setting : settings) arguments.add("--" + setting);
    return new SpringApplicationBuilder(GammaApplication.class)
        .web(WebApplicationType.SERVLET)
        .initializers(
            context -> context.getBeanFactory().registerSingleton("noTests", new NoTests()))
        .run(arguments.toArray(String[]::new));
  }

  Browser browser() {
    return new Browser(
        Integer.parseInt(this.running.getEnvironment().getProperty("local.server.port")));
  }

  void onMailTo(String email, Consumer<String> action) {
    this.receivers.put(email, action);
  }

  @Override
  public void close() {
    try {
      this.running.close();
    } finally {
      this.mailServer.close();
    }
  }
}
