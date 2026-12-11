package it.chalmers.gamma.adapter.primary.rpc.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.security.signin.SignInFactors;
import java.time.Instant;
import java.util.List;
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

    GetConfirmStepResponse page = shown(new ConfirmStep(facade(passkeyAdmin())));

    assertFalse(page.getPasskeyAdded());
    assertFalse(page.getAdminNeedsPasskey());
  }

  @Test
  void passwordSessionWithoutPasskeyFactorShowsPasskeyAddedBannerAfterReplacement() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    GetConfirmStepResponse page = shown(new ConfirmStep(facade(passkeyAdmin())));

    assertTrue(page.getPasskeyAdded());
    assertTrue(page.getAdminNeedsPasskey());
    assertTrue(page.getHasPasskeys());
  }

  @Test
  void aPasswordWithoutTheAuthenticatorCodeIsSentToThatStepAndSeesNoSignInMethods() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    ConfirmStep.Decision decision =
        new ConfirmStep(
                facade(
                    new SignInMethodsFacade.SignInMethodsDTO(
                        true, List.of(), true, false, false, null, false)))
            .decide();

    assertEquals(new ConfirmStep.GoTo("/login/totp"), decision);
  }

  @Test
  void aPasswordWithoutTheEmailCodeIsSentToThatStep() {
    signIn(factor(SignInFactors.PASSWORD, Instant.now()));

    ConfirmStep.Decision decision =
        new ConfirmStep(
                facade(
                    new SignInMethodsFacade.SignInMethodsDTO(
                        true, List.of(), false, false, false, null, false)))
            .decide();

    assertEquals(new ConfirmStep.GoTo("/login/email"), decision);
  }

  private static GetConfirmStepResponse shown(ConfirmStep step) {
    return assertInstanceOf(ConfirmStep.Show.class, step.decide()).page();
  }

  private static SignInMethodsFacade.SignInMethodsDTO passkeyAdmin() {
    return new SignInMethodsFacade.SignInMethodsDTO(
        false,
        List.of(new Passkey("cred-1", "Laptop", Instant.now(), Instant.now())),
        false,
        false,
        false,
        null,
        true);
  }

  private static GrantedAuthority factor(String factor, Instant issuedAt) {
    return FactorGrantedAuthority.withAuthority(factor).issuedAt(issuedAt).build();
  }

  private static void signIn(GrantedAuthority... factors) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated("user-id", null, List.of(factors)));
  }

  private static SignInMethodsFacade facade(SignInMethodsFacade.SignInMethodsDTO methods) {
    return new SignInMethodsFacade(
        null, null, null, null, null, null, null, null, null, null, null, null, null, null) {
      @Override
      public SignInMethodsDTO getMineAtSignInStep() {
        return methods;
      }
    };
  }
}
