package it.chalmers.gamma.groups;

import java.util.Locale;

/**
 * How the pages order and name the types of super groups. Administrators can add types, which come
 * after the ones that are known here.
 */
public final class SuperGroupTypes {

  private SuperGroupTypes() {}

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
