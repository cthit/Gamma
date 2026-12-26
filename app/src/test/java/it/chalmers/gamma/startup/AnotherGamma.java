package it.chalmers.gamma.startup;

import com.sun.net.httpserver.HttpServer;
import it.chalmers.gamma.testing.Browser;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.springframework.beans.BeanUtils;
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
import tools.jackson.databind.json.JsonMapper;

/** A Gamma that starts on its own database, as in production, with its jobs running. */
final class AnotherGamma implements AutoCloseable {

  /** Without this the parts of Gamma that are only for tests would be found too. */
  private static final class NoTests extends TypeExcludeFilter {
    @Override
    public boolean match(MetadataReader type, MetadataReaderFactory factory) throws IOException {
      return type.getResource().getURI().toString().contains("/java/test/");
    }
  }

  private final ConfigurableApplicationContext running;
  private final HttpServer mailServer;
  private final Map<String, Consumer<String>> receivers = new ConcurrentHashMap<>();

  AnotherGamma(JdbcTemplate db, RedisConnectionFactory redis, String... settings)
      throws ClassNotFoundException, IOException {
    var json = JsonMapper.builder().build();
    this.mailServer =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    this.mailServer.createContext(
        "/mail",
        exchange -> {
          var mail = json.readTree(exchange.getRequestBody());
          this.receivers
              .getOrDefault(mail.get("to").asString(), body -> {})
              .accept(mail.get("body").asString());
          exchange.sendResponseHeaders(204, -1);
          exchange.close();
        });
    this.mailServer.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    this.mailServer.start();
    var database = (DriverManagerDataSource) db.getDataSource();
    var sessions = (LettuceConnectionFactory) redis;
    var arguments =
        new ArrayList<>(
            List.of(
                "--server.port=0",
                "--spring.datasource.url=" + database.getUrl(),
                "--spring.datasource.username=" + database.getUsername(),
                "--spring.datasource.password=" + database.getPassword(),
                "--spring.data.redis.host=" + sessions.getHostName(),
                "--spring.data.redis.port=" + sessions.getPort(),
                "--spring.data.redis.database=1",
                "--application.base-url=" + Browser.ORIGIN,
                "--application.files.path=" + Files.createTempDirectory("another-gamma") + "/",
                "--application.gotify.url=http://localhost:"
                    + this.mailServer.getAddress().getPort(),
                "--gamma.dev-services.enabled=false"));
    for (String setting : settings) arguments.add("--" + setting);
    this.running =
        new SpringApplicationBuilder(Class.forName("it.chalmers.gamma.GammaApplication"))
            .web(WebApplicationType.SERVLET)
            .initializers(
                context -> context.getBeanFactory().registerSingleton("noTests", new NoTests()))
            .run(arguments.toArray(String[]::new));
  }

  Browser browser() {
    int port = Integer.parseInt(this.running.getEnvironment().getProperty("local.server.port"));
    try {
      return BeanUtils.instantiateClass(Browser.class.getDeclaredConstructor(int.class), port);
    } catch (NoSuchMethodException error) {
      throw new IllegalStateException(error);
    }
  }

  /** Runs with the text of a mail while Gamma waits for the mail server to answer. */
  void onMailTo(String email, Consumer<String> action) {
    this.receivers.put(email, action);
  }

  @Override
  public void close() {
    this.running.close();
    this.mailServer.stop(0);
  }
}
