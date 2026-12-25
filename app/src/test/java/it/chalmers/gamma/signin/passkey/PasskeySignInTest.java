package it.chalmers.gamma.signin.passkey;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.PasskeyDevice;
import org.junit.jupiter.api.Test;

class PasskeySignInTest extends GammaTest {

  @Test
  void aPasskeySignsInAndAddsAnother() {
    var alice = given.admin("alice");
    var stored = given.passkey(alice);
    var browser = browser();
    assertThat(stored.signIn(browser).body()).contains("\"authenticated\":true");
    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");

    var fresh = new PasskeyDevice();
    assertThat(fresh.register(browser, "New phone").body()).contains("\"success\":true");
    var other = browser();
    assertThat(fresh.signIn(other).body()).contains("\"authenticated\":true");
    assertThat(other.session().getUser().getAdmin()).isTrue();
  }
}
