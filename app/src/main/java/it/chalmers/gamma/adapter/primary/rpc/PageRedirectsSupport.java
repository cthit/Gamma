package it.chalmers.gamma.adapter.primary.rpc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PageRedirectsSupport {

  private PageRedirectsSupport() {}

  public static boolean isSamePath(String location) {
    return location != null
        && location.startsWith("/")
        && location.indexOf('\\') < 0
        && location.chars().noneMatch(Character::isISOControl)
        && !resolvedPath(location).startsWith("//");
  }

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
