package it.chalmers.gamma.testing;

import org.testcontainers.containers.GenericContainer;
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
    return new GenericContainer<>(image).withExposedPorts(6379);
  }
}
