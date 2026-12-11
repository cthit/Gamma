package it.chalmers.gamma.adapter.primary.rpc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Checks for paths that the web interface may be sent to. */
public final class PageRedirectsSupport {

  private PageRedirectsSupport() {}

  /**
   * Whether the location is a path of this site, such as {@code /login?error}. Protocol relative
   * urls ({@code //host}) and backslashes, which browsers treat like slashes, are not. Nor is a
   * path that becomes one once the browser has removed its dot segments, such as {@code /.//host}:
   * the browser's path of it is {@code //host}, which is another site's when it is followed in
   * turn.
   */
  public static boolean isSamePath(String location) {
    return location != null
        && location.startsWith("/")
        && location.indexOf('\\') < 0
        && location.chars().noneMatch(Character::isISOControl)
        && !resolvedPath(location).startsWith("//");
  }

  /**
   * The path of a location that starts with {@code /}, without its query and fragment, with its dot
   * segments removed the way browsers remove them: {@code %2e} is a dot too.
   */
  static String resolvedPath(String location) {
    int end = location.length();
    for (char delimiter : new char[] {'?', '#'}) {
      int index = location.indexOf(delimiter);
      if (index >= 0 && index < end) {
        end = index;
      }
    }
    String[] segments = location.substring(1, end).split("/", -1);
    List<String> path = new ArrayList<>();
    for (int i = 0; i < segments.length; i++) {
      String segment = segments[i].toLowerCase(Locale.ROOT).replace("%2e", ".");
      boolean last = i == segments.length - 1;
      if (segment.equals("..")) {
        if (!path.isEmpty()) {
          path.removeLast();
        }
      } else if (!segment.equals(".")) {
        path.add(segments[i]);
        continue;
      }
      if (last) {
        path.add("");
      }
    }
    return "/" + String.join("/", path);
  }
}
