package it.chalmers.gamma;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Which package writes and reads each table, in {@code database-use.txt}.
 *
 * <p>A table is written by the package that owns it. When another package needs something, prefer
 * to call the owner. If the use is right, copy the new file over the old one, and the reviewer sees
 * it.
 */
class DatabaseUseTest extends GammaTest {

  private static final Path EXPECTED = Path.of("src/test/resources/database-use.txt");
  private static final Path ACTUAL = Path.of("build/database-use.txt");

  private static final Pattern WRITE =
      Pattern.compile("\\b(?:insert\\s+into|merge\\s+into|update|delete\\s+from)\\s+(\\w+)");

  @Test
  void eachPackageUsesTheTablesItIsKnownToUse() throws IOException {
    var tables = tablesAndViews();
    var writers = new TreeMap<String, Set<String>>();
    var readers = new TreeMap<String, Set<String>>();
    for (var source : ArchitectureTest.sources().entrySet()) {
      String user = ArchitectureTest.packageOf(source.getKey());
      String text = source.getValue().toLowerCase(Locale.ROOT);
      collect(WRITE, text, tables, user, writers);
      collect(Pattern.compile("\\b(\\w+)\\b"), text, tables, user, readers);
    }
    var lines =
        tables.stream()
            .map(table -> {
              var writes = writers.getOrDefault(table, Set.of());
              var reads = new TreeSet<>(readers.getOrDefault(table, Set.of()));
              reads.removeAll(writes);
              return "%-45s %-16s %s"
                  .formatted(table, String.join(",", writes), String.join(",", reads))
                  .stripTrailing();
            })
            .collect(Collectors.toList());
    lines.addFirst("%-45s %-16s %s".formatted("TABLE OR VIEW", "WRITTEN BY", "ALSO READ BY"));
    Files.write(ACTUAL, lines);
    assertThat(lines)
        .as("If this is right, copy app/%s to app/%s", ACTUAL, EXPECTED)
        .isEqualTo(Files.readAllLines(EXPECTED));
  }

  private static void collect(
      Pattern names, String text, Set<String> tables, String user, Map<String, Set<String>> found) {
    var matcher = names.matcher(text);
    while (matcher.find()) {
      if (tables.contains(matcher.group(1))) {
        found.computeIfAbsent(matcher.group(1), table -> new TreeSet<>()).add(user);
      }
    }
  }

  private Set<String> tablesAndViews() {
    var names =
        new TreeSet<>(
            db.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema='public'",
                String.class));
    names.remove("flyway_schema_history");
    return names;
  }

  @Test
  void viewsThatOtherPackagesReadHaveNoSecretsAndNoPrivateAddress() {
    assertThat(columns("g_public_profile"))
        .containsExactlyInAnyOrder(
            "user_id",
            "first_name",
            "last_name",
            "cid",
            "nick",
            "avatar_uri",
            "acceptance_year",
            "locked");
    assertThat(columns("g_client_summary"))
        .containsExactlyInAnyOrder(
            "client_uid", "pretty_name", "description", "created_by", "official");
    assertThat(columns("g_client_consent"))
        .containsExactlyInAnyOrder("client_uid", "scopes", "owner_locked");
    assertThat(columns("g_passkey_holder")).containsExactly("name");
  }

  private List<String> columns(String view) {
    return db.queryForList(
        "SELECT column_name FROM information_schema.columns WHERE table_name=?",
        String.class,
        view);
  }
}
