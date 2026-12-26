package it.chalmers.gamma;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.TransactionAttributeSource;
import org.springframework.util.ClassUtils;

class DatabaseUseTest extends GammaTest {

  private static final Set<String> MANAGED_BY_OPERATIONS = Set.of("g_admin_recovery");
  private static final Pattern NAME = Pattern.compile("\\b(\\w+)\\b");
  private static final Pattern WRITE =
      Pattern.compile(
          "\\b(?:insert\\s+into|merge\\s+into|update|delete\\s+from|truncate(?:\\s+table)?)\\s+"
              + "(?:only\\s+)?(?:\"?public\"?\\s*\\.\\s*)?\"?(\\w+)");
  private static final Pattern ASSIGNMENT = Pattern.compile("\\bnew\\.(\\w+)\\s*:?=");

  @Test
  void eachPackageUsesTheTablesItIsKnownToUse() throws IOException {
    var tables = tablesAndViews();
    var writers = new TreeMap<String, Set<String>>();
    var readers = new TreeMap<String, Set<String>>();
    for (var source : ArchitectureTest.sources().entrySet()) {
      String user = ArchitectureTest.packageOf(source.getKey());
      String text = source.getValue().replace("\\\"", "\"").toLowerCase(Locale.ROOT);
      for (var table : matches(WRITE, text, tables)) {
        writers.computeIfAbsent(table, ignored -> new TreeSet<>()).add(user);
      }
      for (var table : matches(NAME, text, tables)) {
        readers.computeIfAbsent(table, ignored -> new TreeSet<>()).add(user);
      }
    }
    var owned = relations("BASE TABLE");
    assertThat(owned).containsAll(MANAGED_BY_OPERATIONS);
    owned.removeAll(MANAGED_BY_OPERATIONS);
    assertThat(writers.keySet()).as("Tables with a Java writer").containsExactlyElementsOf(owned);
    writers.forEach((table, packages) -> {
      assertThat(packages).as("Java packages writing %s", table).hasSize(1);
      var owner = packages.iterator().next();
      for (var reader : readers.get(table)) {
        assertThat(ArchitectureTest.mayUse(reader, owner))
            .as("%s reads %s directly from a later package, %s", reader, table, owner)
            .isTrue();
      }
    });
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
    verify("database-use.txt", lines);
  }

  @Test
  void readOnlyTransactionsUseOneSnapshot(
      @Autowired ApplicationContext context, @Autowired TransactionAttributeSource transactions) {
    var isolation = new TreeMap<String, Integer>();
    for (String bean : context.getBeanDefinitionNames()) {
      var type = context.getType(bean, false);
      if (type == null || !type.getName().startsWith("it.chalmers.gamma.")) continue;
      var target = ClassUtils.getUserClass(type);
      for (var method : target.getDeclaredMethods()) {
        int flags = method.getModifiers();
        if (Modifier.isPrivate(flags) || Modifier.isStatic(flags) || method.isSynthetic()) continue;
        var transaction = transactions.getTransactionAttribute(method, target);
        if (transaction != null && transaction.isReadOnly()) {
          isolation.put(method.toString(), transaction.getIsolationLevel());
        }
      }
    }
    assertThat(isolation).isNotEmpty();
    isolation.forEach((method, level) ->
        assertThat(level).as(method).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ));
  }

  @Test
  void databaseEffectsIncludeCascadesTriggersViewsAndOperations() throws IOException {
    var lines = new ArrayList<String>();
    lines.add("FOREIGN KEYS");
    lines.addAll(
        db.queryForList(
            """
            SELECT (child.relname || ' ' || pg_get_constraintdef(fk.oid)) COLLATE "C"
            FROM pg_constraint fk JOIN pg_class child ON child.oid=fk.conrelid
            WHERE fk.contype='f' AND child.relnamespace=current_schema()::regnamespace
            ORDER BY 1
            """,
            String.class));

    var tables = tablesAndViews();
    lines.add("");
    lines.add("TRIGGERS AND THEIR WRITES");
    db.query(
        """
        SELECT source.relname,t.tgname,t.tgenabled,f.prosrc
        FROM pg_trigger t JOIN pg_class source ON source.oid=t.tgrelid
        JOIN pg_proc f ON f.oid=t.tgfoid
        WHERE NOT t.tgisinternal AND source.relnamespace=current_schema()::regnamespace
        ORDER BY source.relname COLLATE "C",t.tgname COLLATE "C"
        """,
        row -> {
          var trigger = row.getString("relname") + "." + row.getString("tgname");
          assertThat(row.getString("tgenabled")).as(trigger).isEqualTo("O");
          var body = row.getString("prosrc").toLowerCase(Locale.ROOT);
          assertThat(body)
              .as(trigger + " must declare write targets statically")
              .doesNotContainPattern("\\bexecute\\b");
          var writes = matches(WRITE, body, tables);
          ASSIGNMENT.matcher(body).results().forEach(m -> writes.add("new." + m.group(1)));
          lines.add(trigger + " -> " + String.join(", ", writes));
        });

    lines.add("");
    lines.add("VIEWS AND THEIR SOURCES");
    lines.addAll(
        db.queryForList(
            """
            SELECT view_name || ' <- ' || string_agg(table_name, ', ' ORDER BY table_name COLLATE "C")
            FROM information_schema.view_table_usage
            WHERE view_schema=current_schema() AND table_schema=current_schema()
            GROUP BY view_name ORDER BY view_name COLLATE "C"
            """,
            String.class));
    lines.add("");
    lines.add("OPERATIONS SCRIPT WRITES");
    lines.addAll(operationWrites(tables));
    verify("database-effects.txt", lines);
  }

  private static List<String> operationWrites(Set<String> tables) throws IOException {
    var directory = Path.of("..", "operations");
    var lines = new ArrayList<String>();
    try (var files = Files.walk(directory)) {
      for (var script : files.filter(file -> file.toString().endsWith(".sql")).sorted().toList()) {
        var writes = matches(WRITE, Files.readString(script).toLowerCase(Locale.ROOT), tables);
        if (script.getFileName().toString().startsWith("check-")) {
          assertThat(writes).as("Writes by pre-upgrade check %s", script).isEmpty();
        }
        if (!writes.isEmpty()) {
          lines.add(directory.relativize(script) + " -> " + String.join(", ", writes));
        }
      }
    }
    return lines;
  }

  private static void verify(String file, List<String> lines) throws IOException {
    var actual = Path.of("build", file);
    var expected = Path.of("src/test/resources", file);
    Files.write(actual, lines);
    assertThat(lines)
        .as("If this is right, copy app/%s to app/%s", actual, expected)
        .isEqualTo(Files.readAllLines(expected));
  }

  private static Set<String> matches(Pattern pattern, String text, Set<String> tables) {
    return pattern
        .matcher(text)
        .results()
        .map(match -> match.group(1))
        .filter(tables::contains)
        .collect(Collectors.toCollection(TreeSet::new));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "insert into g_user",
        "merge into public.g_user",
        "update only public.\"g_user\"",
        "delete from \"public\".\"g_user\"",
        "truncate table only g_user",
        "truncate public.g_user"
      })
  void recognizesQualifiedAndQuotedWriteTargets(String sql) {
    assertThat(matches(WRITE, sql, Set.of("g_user"))).containsExactly("g_user");
  }

  private Set<String> tablesAndViews() {
    var all = relations("BASE TABLE");
    all.addAll(relations("VIEW"));
    return all;
  }

  private Set<String> relations(String type) {
    return new TreeSet<>(
        db.queryForList(
            """
            SELECT table_name FROM information_schema.tables
            WHERE table_schema=current_schema() AND table_type=? AND table_name<>'flyway_schema_history'
            """,
            String.class,
            type));
  }

  @Test
  void viewsThatOtherPackagesReadHaveNoSecretsAndNoPrivateAddress() {
    assertThat(columns("g_current_group_images"))
        .containsExactlyInAnyOrder("group_id", "avatar_uri", "banner_uri");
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
        "SELECT column_name FROM information_schema.columns WHERE table_schema=current_schema() AND table_name=?",
        String.class,
        view);
  }
}
