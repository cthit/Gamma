package it.chalmers.gamma.accounts;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

/** What the database holds, to see that a refused change left nothing behind. */
final class Stored {

  private Stored() {}

  /** Every row of every table, as JSON. */
  static Map<String, String> everything(JdbcTemplate db) {
    String rowsOfEachTable =
        db
            .queryForList(
                "SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname='public'",
                String.class)
            .stream()
            .map(table ->
                "SELECT '%1$s',(SELECT coalesce(json_agg(r ORDER BY r::text)::text,'') FROM %1$s r)"
                    .formatted(table))
            .collect(Collectors.joining(" UNION ALL "));
    var rows = new TreeMap<String, String>();
    db.query(
        rowsOfEachTable,
        row -> {
          rows.put(row.getString(1), row.getString(2));
        });
    return rows;
  }

  /** The tables that mention an id or another text. */
  static Set<String> tablesWith(JdbcTemplate db, String text) {
    return everything(db).entrySet().stream()
        .filter(table -> table.getValue().contains(text))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }
}
