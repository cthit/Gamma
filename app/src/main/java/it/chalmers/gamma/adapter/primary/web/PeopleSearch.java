package it.chalmers.gamma.adapter.primary.web;

import it.chalmers.gamma.app.user.UserFacade;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Finds people by any mix of first name, last name, nick and cid, so "jim halpert", "halpert jim"
 * and "jhal" all find Jim Halpert. Case and accents don't matter ("ake" finds "Åke"). Every word of
 * the query must start a word of one of those, or be part of the cid.
 */
final class PeopleSearch {

  private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
  private static final Pattern WORD_SEPARATORS = Pattern.compile("[\\s\\-_.'’]+");

  private PeopleSearch() {}

  static boolean matches(UserFacade.UserDTO user, String query) {
    if (query == null || query.isBlank()) {
      return true;
    }
    List<String> words =
        Arrays.stream(
                WORD_SEPARATORS.split(
                    fold(user.firstName() + " " + user.lastName() + " " + user.nick())))
            .filter(word -> !word.isEmpty())
            .toList();
    String nick = fold(user.nick());
    String cid = fold(user.cid());

    // The query is split like the names, so "anne-marie" finds Anne-Marie.
    return Arrays.stream(WORD_SEPARATORS.split(fold(query).trim()))
        .filter(token -> !token.isEmpty())
        .allMatch(token ->
            cid.contains(token)
                || nick.startsWith(token)
                || words.stream().anyMatch(word -> word.startsWith(token)));
  }

  static String fold(String text) {
    return ACCENTS
        .matcher(Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD))
        .replaceAll("")
        .toLowerCase(Locale.ROOT);
  }
}
