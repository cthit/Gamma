package it.chalmers.gamma.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A path that a browser may be sent to. It must stay within Gamma, so that a link to Gamma can't
 * lead to a site that looks like it.
 */
public final class LocalPath {

  private LocalPath() {}

  public static boolean is(String location) {
    return location != null
        && location.startsWith("/")
        && location.indexOf('\\') < 0
        && location.chars().noneMatch(Character::isISOControl)
        && !resolvedPath(location).startsWith("//");
  }

  /** The path that a browser opens, where {@code .} and {@code ..} are gone. */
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
