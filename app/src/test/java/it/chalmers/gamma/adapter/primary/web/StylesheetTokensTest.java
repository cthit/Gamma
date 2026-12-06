package it.chalmers.gamma.adapter.primary.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Keeps spacing, font sizes and corner radii on the design tokens in main.css (--space-*, --text-*,
 * --radius-*), so the same distances repeat across every page. Lengths may only be written in the
 * custom properties that define the tokens.
 */
class StylesheetTokensTest {

  private static final Pattern DECLARATION = Pattern.compile("([a-z-]+)\\s*:\\s*([^;{}]+)(?=[;}])");

  private static final Pattern TOKENISED_PROPERTY =
      Pattern.compile(
          "margin(-[a-z-]+)?|padding(-[a-z-]+)?|gap|row-gap|column-gap|inset(-[a-z-]+)?"
              + "|top|right|bottom|left|scroll-margin(-[a-z-]+)?|scroll-padding(-[a-z-]+)?"
              + "|font-size|border(-[a-z]+)*-radius");

  // An absolute or font-relative length. Percentages and viewport units are allowed, they scale
  // with the page rather than set a distance. Zero lengths (as in env() fallbacks) are allowed too.
  private static final Pattern RAW_LENGTH =
      Pattern.compile("(?<![\\w.-])-?(\\d*\\.?\\d+)(px|rem|em|ch|ex|pt)\\b");

  @Test
  void spacingFontSizesAndRadiiUseTokens() throws IOException {
    String css;
    try (InputStream in = getClass().getResourceAsStream("/static/css/main.css")) {
      css = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    css = css.replaceAll("(?s)/\\*.*?\\*/", "");

    List<String> violations = new ArrayList<>();
    Matcher declaration = DECLARATION.matcher(css);
    while (declaration.find()) {
      String property = declaration.group(1);
      String value = declaration.group(2).trim();
      if (TOKENISED_PROPERTY.matcher(property).matches() && hasRawLength(value)) {
        violations.add(property + ": " + value);
      }
    }

    assertEquals(
        List.of(),
        violations,
        "Use the --space-*, --text-* and --radius-* tokens instead of lengths");
  }

  private static boolean hasRawLength(String value) {
    Matcher length = RAW_LENGTH.matcher(value);
    while (length.find()) {
      if (Double.parseDouble(length.group(1)) != 0) {
        return true;
      }
    }
    return false;
  }
}
