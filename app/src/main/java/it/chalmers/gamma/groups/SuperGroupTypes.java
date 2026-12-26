package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;

import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The types of super groups, such as committee. Administrators can add more. An API key can be
 * limited to some of them.
 */
@Service
public class SuperGroupTypes {
  public static final Rule NAME =
      all(
          NOT_EMPTY,
          matches("^([a-z]{3,30})$", "must be made using a-z, with length between 3-30"));

  private final Db db;

  SuperGroupTypes(Db db) {
    this.db = db;
  }

  static Refusal notFound() {
    return Refusal.notFound("Super group type not found");
  }

  /** In the order of the alphabet, whatever language the database is set to. */
  public List<String> list() {
    return this.db.list(
        """
        SELECT super_group_type_name AS type FROM g_super_group_type
        ORDER BY super_group_type_name COLLATE "C"
        """,
        row -> row.text("type"));
  }

  boolean has(String type) {
    return this.db.exists("SELECT 1 FROM g_super_group_type WHERE super_group_type_name=?", type);
  }

  @Transactional
  public void add(String type) {
    int added =
        this.db.update(
            """
            INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now())
            ON CONFLICT DO NOTHING
            """,
            type);
    if (added == 0) throw Refusal.field("type", "Type already exist");
  }

  @Transactional
  public void delete(String type) {
    if (!has(type)) throw notFound();
    if (this.db.exists("SELECT 1 FROM g_super_group WHERE super_group_type_name=?", type)) {
      throw usedBySuperGroups();
    }
    if (this.db.exists("SELECT 1 FROM g_key_group_type WHERE super_group_type_name=?", type)) {
      throw usedByApiKeys();
    }
    try {
      this.db.update("DELETE FROM g_super_group_type WHERE super_group_type_name=?", type);
    } catch (DataIntegrityViolationException e) {
      // Someone started to use the type after the checks.
      throw Db.violates(e, "g_super_group_super_group_type_name_fkey")
          ? usedBySuperGroups()
          : usedByApiKeys();
    }
  }

  private static Refusal usedBySuperGroups() {
    return Refusal.notPossible(
        "Super groups still have this type. Change their type before deleting it.");
  }

  private static Refusal usedByApiKeys() {
    return Refusal.notPossible(
        "API keys still use this type. Remove it from their settings before deleting it.");
  }

  /**
   * Whether super groups of this type are the alumni of another one. Rows from before Gamma checked
   * the names of types can have capital letters.
   */
  public static boolean isAlumni(String type) {
    return "alumni".equalsIgnoreCase(type);
  }

  /** Where pages put this type. Those that Gamma doesn't know come just before the alumni. */
  static int rank(String type) {
    return switch (type.toLowerCase(Locale.ROOT)) {
      case "board" -> 0;
      case "committee" -> 1;
      case "society" -> 2;
      case "functionaries" -> 3;
      case "alumni" -> 5;
      default -> 4;
    };
  }

  /** The heading above the super groups of this type. */
  public static String label(String type) {
    return switch (type.toLowerCase(Locale.ROOT)) {
      case "board" -> "Board";
      case "committee" -> "Committees";
      case "society" -> "Societies";
      case "functionaries" -> "Functionaries";
      case "alumni" -> "Alumni";
      default ->
          type.isEmpty() ? type : type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
    };
  }
}
