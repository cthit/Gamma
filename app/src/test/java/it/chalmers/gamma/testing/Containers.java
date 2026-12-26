package it.chalmers.gamma.testing;

import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.HostPortWaitStrategy;
import org.testcontainers.postgresql.PostgreSQLContainer;

public final class Containers {

  private Containers() {}

  static PostgreSQLContainer postgres() {
    String image = System.getenv().getOrDefault("GAMMA_TEST_POSTGRES_IMAGE", "postgres:16");
    return new PostgreSQLContainer(image)
        .withCommand(
            "postgres",
            "-c",
            "shared_preload_libraries=pg_stat_statements",
            "-c",
            "fsync=off",
            "-c",
            "full_page_writes=off",
            "-c",
            "synchronous_commit=off",
            "-c",
            "max_connections=200");
  }

  public static GenericContainer<?> redis() {
    String image = System.getenv().getOrDefault("GAMMA_TEST_REDIS_IMAGE", "redis:5.0");
    return new GenericContainer<>(image)
        .withExposedPorts(6379)
        .waitingFor(new RedisReady())
        .withStartupAttempts(2);
  }

  private static final class RedisReady extends HostPortWaitStrategy {
    @Override
    protected void waitUntilReady() {
      super.waitUntilReady();
      var container = this.waitStrategyTarget;
      var address = RedisURI.create(container.getHost(), container.getMappedPort(6379));
      address.setTimeout(Duration.ofSeconds(5));
      try (var client = RedisClient.create(address);
          var connection = client.connect()) {
        if (!"PONG".equals(connection.sync().ping())) {
          throw new IllegalStateException("Redis did not answer PING");
        }
      }
    }
  }
}
