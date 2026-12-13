package it.chalmers.gamma.adapter.primary.rpc.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.SignInConfirmation;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.security.signin.SignInFactors;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class ConfirmStepTest {

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void upgradedSessionWithMergedPasswordFactorDoesNotShowPasskeyAddedBanner() {
    signIn(
        factor(SignInFactors.PASSWORD, Instant.now().minusSeconds(1200)),
        factor(SignInFactors.PASSKEY, Instant.now().minusSeconds(900)));

    GetConfirmStepResponse page = shown(new ConfirmStep(confirmation(passkeyAdmin())));

    assertFalse(page.getPasskeyAdded());
    assertFalse(page.getAdminNeedsPasskey());
  }

  @Test
  void passwordSessionWithoutPasskeyFactorShowsPasskeyAddedBannerAfterReplacement() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    GetConfirmStepResponse page = shown(new ConfirmStep(confirmation(passkeyAdmin())));

    assertTrue(page.getPasskeyAdded());
    assertTrue(page.getAdminNeedsPasskey());
    assertTrue(page.getHasPasskeys());
  }

  @Test
  void aPasswordWithoutTheAuthenticatorCodeIsSentToThatStepAndSeesNoSignInMethods() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    ConfirmStep.Decision decision =
        new ConfirmStep(confirmation(methods(false, true, false, true))).decide();

    assertEquals(new ConfirmStep.GoTo("/login/totp"), decision);
  }

  @Test
  void aPasswordWithoutTheEmailCodeIsSentToThatStep() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    ConfirmStep.Decision decision =
        new ConfirmStep(confirmation(methods(false, true, false, false))).decide();

    assertEquals(new ConfirmStep.GoTo("/login/email"), decision);
  }

  private static GetConfirmStepResponse shown(ConfirmStep step) {
    return assertInstanceOf(ConfirmStep.Show.class, step.decide()).page();
  }

  private static UserSignInMethods passkeyAdmin() {
    return methods(true, false, true, false);
  }

  private static UserSignInMethods methods(
      boolean admin, boolean password, boolean passkey, boolean totp) {
    return new UserSignInMethods(
        UserId.generate(), admin, password, passkey, totp, false, false, new SessionState(0, null));
  }

  private static GrantedAuthority factor(String factor, Instant issuedAt) {
    return FactorGrantedAuthority.withAuthority(factor).issuedAt(issuedAt).build();
  }

  private static void signIn(GrantedAuthority... factors) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated("user-id", null, List.of(factors)));
  }

  private static SignInConfirmation confirmation(UserSignInMethods methods) {
    Actor.SigningIn actor =
        () ->
            new GammaUser(
                methods.userId(),
                new Cid("alex"),
                new Nick("Alex"),
                new FirstName("Alex"),
                new LastName("Person"),
                new AcceptanceYear(2026),
                null,
                null);
    return new SignInConfirmation(new AccessGuard(() -> actor, null), id -> Optional.of(methods));
  }
}
