package it.chalmers.gamma.adapter.primary.rpc.directory;

import it.chalmers.gamma.app.directory.GroupRoster;
import it.chalmers.gamma.app.directory.Yearbook;
import java.util.Comparator;
import java.util.Locale;

public final class SuperGroupTypes {

  private SuperGroupTypes() {}

  public static final Comparator<GroupRoster> NEWEST_LAST = Yearbook.NEWEST_LAST;

  public static boolean isAlumni(String type) {
    return Yearbook.isAlumni(type);
  }

  public static int rank(String type) {
    return switch (type.toLowerCase(Locale.ROOT)) {
      case "board" -> 0;
      case "committee" -> 1;
      case "society" -> 2;
      case "functionaries" -> 3;
      case "alumni" -> 5;
      default -> 4;
    };
  }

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
