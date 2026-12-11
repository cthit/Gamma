package it.chalmers.gamma.adapter.primary.rpc.directory;

import it.chalmers.gamma.app.group.GroupFacade;
import java.util.Comparator;
import java.util.Locale;

/** How super group types and groups are ordered and named in the web interface. */
public final class SuperGroupTypes {

  private SuperGroupTypes() {}

  /** Groups by their year, then by when they were created, oldest first. */
  public static final Comparator<GroupFacade.GroupWithMembersDTO> NEWEST_LAST =
      Comparator.comparingInt((GroupFacade.GroupWithMembersDTO group) ->
              GroupFacade.yearOf(group.yearStart(), group.createdAt()))
          .thenComparing(GroupFacade.GroupWithMembersDTO::createdAt);

  public static boolean isAlumni(String type) {
    return "alumni".equalsIgnoreCase(type);
  }

  /** Board first and alumni last; types Gamma doesn't know of go in between. */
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

  /** The plural label of a type, such as "Committees". */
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
