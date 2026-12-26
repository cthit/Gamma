package it.chalmers.gamma.signin;

import static it.chalmers.gamma.signin.Factor.EMAIL;
import static it.chalmers.gamma.signin.Factor.PASSKEY;
import static it.chalmers.gamma.signin.Factor.PASSWORD;
import static it.chalmers.gamma.signin.Factor.TOTP;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.SessionState;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Which factors sign someone in. The first combination decides which step they are sent to, so the
 * order matters too.
 */
class RequiredFactorsTest {

  private static final List<Factor> KEY = List.of(PASSKEY);
  private static final List<Factor> APP = List.of(PASSWORD, TOTP);
  private static final List<Factor> MAIL = List.of(PASSWORD, EMAIL);

  private boolean admin;
  private boolean password;
  private boolean passkey;
  private boolean totp;
  private boolean addingPasskey;

  @Test
  void aMemberWithoutAnAppIsMailedACode() {
    this.password = true;
    assertThat(accepted()).containsExactly(MAIL, KEY);
    assertThat(accepted(PASSWORD, EMAIL)).containsExactly(MAIL, KEY);
  }

  @Test
  void anAppReplacesTheMail() {
    this.password = this.totp = true;
    assertThat(accepted()).containsExactly(APP, KEY);
    assertThat(accepted(PASSKEY)).containsExactly(KEY, APP);
  }

  @Test
  void aPasskeyIsAskedForFirstUnlessTheyBeganWithThePassword() {
    this.password = this.passkey = true;
    assertThat(accepted()).containsExactly(KEY, MAIL);
    assertThat(accepted(PASSWORD)).containsExactly(MAIL, KEY);
    this.totp = true;
    assertThat(accepted()).containsExactly(KEY, APP);
    assertThat(accepted(PASSWORD)).containsExactly(APP, KEY);
  }

  @Test
  void aSessionThatShowedACodeOfAnAppThatIsGoneStillCounts() {
    this.password = true;
    assertThat(accepted(PASSWORD, TOTP)).containsExactly(MAIL, APP, KEY);
    this.passkey = true;
    assertThat(accepted(TOTP)).containsExactly(KEY, MAIL, APP);
  }

  @Test
  void withoutAPasswordOnlyAPasskeyWillDo() {
    this.passkey = this.totp = true;
    assertThat(accepted()).containsExactly(KEY);
    assertThat(accepted(PASSWORD, TOTP)).containsExactly(KEY);
  }

  @Test
  void anAdministratorNeedsAPasskeyAndUsesThePasswordOnlyToAddTheFirstOne() {
    this.admin = this.password = true;
    assertThat(accepted(PASSWORD)).containsExactly(KEY);
    this.addingPasskey = true;
    assertThat(accepted()).containsExactly(List.of(PASSWORD), KEY);
    this.totp = true;
    assertThat(accepted()).containsExactly(APP, KEY);
    this.passkey = true;
    assertThat(accepted(PASSWORD, TOTP)).containsExactly(KEY);
  }

  private List<List<Factor>> accepted(Factor... shown) {
    var methods =
        new SignInMethods(
            UserId.generate(),
            this.admin,
            this.password,
            this.passkey,
            this.totp,
            false,
            false,
            new SessionState(0, null));
    return methods.factorsInPromptOrder(this.addingPasskey, Set.of(shown));
  }
}
