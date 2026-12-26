package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The files of the web interface. The tests run without the built one, so these are the files that
 * need no build, and a script in the test resources that is named as the build would.
 */
class WebFilesTest extends GammaTest {

  private static final String SCRIPT = "/assets/index-0a1b2c3d.js";
  private static final String PICTURE = "/img/itlogo.svg";

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        SCRIPT + " | text/javascript | max-age=31536000, public, immutable",
        PICTURE + " | image/svg+xml | max-age=86400, public"
      })
  void aFileIsForEveryoneAndKeptByBrowsers(String path, String type, String cache) {
    for (var browser : new Browser[] {browser(), signIn(given.member("alice"))}) {
      var file = browser.get(path);

      assertThat(file.status()).isEqualTo(200);
      assertThat(file.bytes()).isNotEmpty();
      assertThat(file.header("Content-Type")).startsWith(type);
      assertThat(file.headers("Cache-Control")).containsExactly(cache);
      assertThat(file.header("Pragma")).isNull();
      assertThat(file.header("Expires")).isNull();
      assertThat(file.headers("X-Content-Type-Options")).containsExactly("nosniff");
      assertThat(file.headers("Set-Cookie")).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {SCRIPT, PICTURE, "/robots.txt"})
  void aFileThatDidNotChangeIsNotSentAgain(String path) {
    var browser = browser();
    String changed = browser.get(path).header("Last-Modified");

    var again = browser.send(browser.request(path).header("If-Modified-Since", changed).build());

    assertThat(again.status()).isEqualTo(304);
    assertThat(again.bytes()).isEmpty();
  }

  @Test
  void searchEnginesAreAskedToStayAwayAndAskEveryTime() {
    var robots = browser().get("/robots.txt");

    assertThat(robots.status()).isEqualTo(200);
    assertThat(robots.header("Content-Type")).startsWith("text/plain");
    assertThat(robots.header("Cache-Control")).contains("no-store");
    assertThat(robots.headers("Set-Cookie")).isEmpty();
    assertThat(robots.body()).isEqualToIgnoringNewLines("User-agent: *Disallow: /");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/assets/gone.js", "/assets/", "/assets/robots.txt", "/img/gone.svg"})
  void onlyAFileThatExistsIsKept(String path) {
    var missing = browser().get(path);

    assertThat(missing.status()).isEqualTo(404);
    assertThat(missing.headers("Cache-Control")).containsExactly("no-store");
  }
}
