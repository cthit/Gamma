package it.chalmers.gamma.testing;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

record TestTables(JdbcTemplate db) {

  private List<String> names() {
    return this.db.queryForList(
        """
        SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public'
        AND tablename NOT IN ('flyway_schema_history','g_application_secret')
        ORDER BY tablename
        """,
        String.class);
  }

  void clearWithoutRunningTriggers() {
    var deletes =
        names().stream()
            .map(table -> "DELETE FROM " + table + ";")
            .collect(Collectors.joining("\n"));
    this.db.execute(
        """
        DO $$
        BEGIN
          SET LOCAL session_replication_role = replica;
          %s
          SET LOCAL session_replication_role = origin;
        END $$
        """
            .formatted(deletes));
  }

  Map<String, String> contents() {
    String rowsOfEachTable =
        names().stream()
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
}
