package it.chalmers.gamma.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

public final class Servers {

  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer("postgres:16")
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

  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:5.0").withExposedPorts(6379);

  static final Mailbox MAIL = new Mailbox();

  private static final Path TEST_DIRECTORY;
  static final Path UPLOADS;

  static {
    try {
      TEST_DIRECTORY = Files.createTempDirectory("gamma-tests-");
      UPLOADS = Files.createDirectory(TEST_DIRECTORY.resolve("uploads"));
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    Runtime.getRuntime().addShutdownHook(new Thread(Servers::close));
    Startables.deepStart(POSTGRES, REDIS).join();
  }

  private Servers() {}

  public static JdbcTemplate emptyDatabase() {
    String name = "t" + UUID.randomUUID().toString().replace("-", "");
    try (var connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var statement = connection.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
    String url =
        "jdbc:postgresql://%s:%d/%s"
            .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name);
    return new JdbcTemplate(
        new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()));
  }

  static void emptyUploads() {
    try (var files = Files.walk(UPLOADS)) {
      for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
        boolean kept = file.equals(UPLOADS) || file.getFileName().toString().startsWith("default_");
        if (!kept) Files.delete(file);
      }
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
  }

  public static Path newServerDirectory() throws IOException {
    return Files.createTempDirectory(TEST_DIRECTORY, "instance-");
  }

  private static void close() {
    MAIL.close();
    FileSystemUtils.deleteRecursively(TEST_DIRECTORY.toFile());
  }
}
