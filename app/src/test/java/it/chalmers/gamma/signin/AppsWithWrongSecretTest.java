package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import it.chalmers.gamma.platform.MasterSecret;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.testing.StoredMasterSecret;
import org.junit.jupiter.api.Test;

/** Gamma checks when it starts that it can read the authenticator apps it has stored. */
class AppsWithWrongSecretTest extends SignInTest {

  @Test
  void gammaDoesNotStartWithTheWrongApplicationSecret() {
    var alice = memberWithTotp("alice");
    var right =
        new AuthenticatorApps(new Db(db), new MasterSecret(StoredMasterSecret.of(db).value()));
    var wrong = new AuthenticatorApps(new Db(db), new MasterSecret(new byte[MasterSecret.BYTES]));

    assertThatCode(right::checkThatAllCanBeRead).doesNotThrowAnyException();
    assertThatIllegalStateException()
        .isThrownBy(wrong::checkThatAllCanBeRead)
        .withMessageContaining(alice.id().toString())
        .withMessageContaining("Restore the application secret from a backup");
  }
}
