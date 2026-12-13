package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.MailedCode;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.FactorAuthorizationDecision;
import org.springframework.security.authorization.RequiredFactorError;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;

class EmailFactorAuthorizationTest {

  private final UserId userId = new UserId(UUID.randomUUID());

  @Test
  void aPasswordWithoutAnAuthenticatorAppAlsoNeedsTheEmailCode() {
    UserSignInMethods user = user(false, true, false, false);

    FactorAuthorizationDecision denied =
        (FactorAuthorizationDecision) signedIn(user, SignInFactors.PASSWORD);
    assertFalse(denied.isGranted());
    assertEquals(SignInFactors.EMAIL, firstMissing(denied));

    assertTrue(signedIn(user, SignInFactors.PASSWORD, SignInFactors.EMAIL).isGranted());
    assertTrue(signedIn(user, SignInFactors.PASSKEY).isGranted());
  }

  @Test
  void accountsWithAnAuthenticatorAppAreAskedForItsCodeNotTheEmail() {
    UserSignInMethods user = user(false, true, false, true);

    FactorAuthorizationDecision denied =
        (FactorAuthorizationDecision) signedIn(user, SignInFactors.PASSWORD, SignInFactors.EMAIL);
    assertFalse(denied.isGranted());
    assertEquals(SignInFactors.TOTP, firstMissing(denied));
    assertTrue(signedIn(user, SignInFactors.PASSWORD, SignInFactors.TOTP).isGranted());
  }

  @Test
  void aSessionThatGaveAnAuthenticatorCodeKeepsWorkingAfterTheAppIsRemoved() {
    UserSignInMethods user = user(false, true, false, false);
    assertTrue(signedIn(user, SignInFactors.PASSWORD, SignInFactors.TOTP).isGranted());
  }

  @Test
  void adminsAndAccountsWithoutAPasswordAreNotAskedForAnEmailCode() {
    UserSignInMethods passwordless = user(false, false, true, false);
    assertTrue(signedIn(passwordless, SignInFactors.PASSKEY).isGranted());

    UserSignInMethods admin = user(true, true, false, false);
    assertFalse(SignInAuthorizationManagers.needsEmailCode(admin));
    assertTrue(
        managers(admin)
            .mayAddPasskey()
            .authorize(() -> authentication(SignInFactors.PASSWORD), null)
            .isGranted());
  }

  @Test
  void recentConfirmationNeedsARecentEmailCodeAsWell() {
    UserSignInMethods user = user(false, true, false, false);
    Instant old = Instant.now().minus(SignInFactors.CONFIRMATION_VALIDITY).minusSeconds(1);
    Authentication staleEmail =
        authentication(
            factor(SignInFactors.PASSWORD, Instant.now()), factor(SignInFactors.EMAIL, old));

    FactorAuthorizationDecision denied =
        (FactorAuthorizationDecision)
            managers(user).recentlySignedIn().authorize(() -> staleEmail, null);
    assertFalse(denied.isGranted());
    assertEquals(SignInFactors.EMAIL, firstMissing(denied));
  }

  @Test
  void onlyPasswordSessionsThatNeedTheCodeMayOpenTheEmailStep() {
    SignInAuthorizationManagers needsCode = managers(user(false, true, false, false));
    assertTrue(
        needsCode
            .signingInWithEmail()
            .authorize(() -> authentication(SignInFactors.PASSWORD), null)
            .isGranted());
    assertFalse(
        needsCode
            .signingInWithEmail()
            .authorize(() -> authentication(SignInFactors.PASSKEY), null)
            .isGranted());

    for (UserSignInMethods user :
        List.of(
            user(true, true, false, false),
            user(false, true, false, true),
            user(false, false, true, false))) {
      assertFalse(
          managers(user)
              .signingInWithEmail()
              .authorize(() -> authentication(SignInFactors.PASSWORD), null)
              .isGranted());
    }
  }

  @Test
  void passwordlessConfirmationReadsOneSnapshotForBothFreshnessAndRequiredFactors() {
    var reads = new AtomicInteger();
    var checks =
        new SignInAuthorizationManagers(
            id -> {
              reads.incrementAndGet();
              return Optional.of(user(false, false, true, false));
            },
            null);
    var stale = authentication(factor(SignInFactors.PASSKEY, Instant.now().minusSeconds(1200)));
    assertFalse(checks.recentlySignedInIfPasswordless().authorize(() -> stale, null).isGranted());
    assertEquals(1, reads.get());
    var current = authentication(SignInFactors.PASSKEY);
    assertTrue(checks.recentlySignedInIfPasswordless().authorize(() -> current, null).isGranted());
    assertEquals(2, reads.get());
  }

  @Test
  void bothPasswordChallengesRejectLockedAndRevokedSessions() {
    var password = authentication(SignInFactors.PASSWORD);
    for (boolean totp : List.of(true, false)) {
      for (boolean locked : List.of(true, false)) {
        var session = new SessionState(locked ? 0 : 1, null);
        var checks =
            managers(
                new UserSignInMethods(userId, false, true, false, totp, true, locked, session));
        var challenge = totp ? checks.signingInWithTotp() : checks.signingInWithEmail();
        assertFalse(challenge.authorize(() -> password, null).isGranted());
      }
    }
  }

  @Test
  void theCodeIsCheckedAgainstTheAddressItWasMailedToAndWrongOnesAreLimited() {
    Map<String, Long> counts = new HashMap<>();
    GammaUser account =
        new GammaUser(
            this.userId,
            new Cid("alice"),
            new Nick("alice"),
            new FirstName("Test"),
            new LastName("Person"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("alice@example.org"), 0, false, null));
    EmailSignInCodes codes =
        new EmailSignInCodes(
            new ThrottlingService(null) {
              @Override
              public long count(String key) {
                return counts.merge(key, 1L, Long::sum);
              }

              @Override
              public void uncount(String key) {
                counts.merge(key, -1L, Long::sum);
              }
            },
            () -> (Actor.SigningIn) () -> this.userId,
            null,
            null,
            id -> Optional.of(account));
    EmailCodeAuthenticationProvider provider = new EmailCodeAuthenticationProvider(codes);
    MailedCode sent = new MailedCode(new SentCode("123456", Instant.now()), "alice@example.org");
    String name = this.userId.value().toString();

    Authentication result =
        provider.authenticate(new EmailCodeAuthenticationRequestToken(name, "123456", sent));
    assertTrue(
        result.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(SignInFactors.EMAIL::equals));

    assertThrows(
        EmailCodeExpiredException.class,
        () -> provider.authenticate(new EmailCodeAuthenticationRequestToken(name, "123456", null)));
    assertThrows(
        EmailCodeExpiredException.class,
        () ->
            provider.authenticate(
                new EmailCodeAuthenticationRequestToken(
                    name, "123456", new MailedCode(sent.code(), "former@example.org"))));
    assertNotNull(
        provider.authenticate(
            new EmailCodeAuthenticationRequestToken(
                name, "123456", new MailedCode(sent.code(), null))));
    assertThrows(
        EmailCodeExpiredException.class,
        () ->
            provider.authenticate(
                new EmailCodeAuthenticationRequestToken(
                    name,
                    "123456",
                    new MailedCode(
                        new SentCode(
                            "123456",
                            Instant.now().minus(EmailSignInCodes.VALIDITY).minusSeconds(1)),
                        "alice@example.org"))));

    for (int i = 0; i < EmailSignInCodes.MAX_WRONG_CODES_PER_DAY; i++) {
      assertThrows(
          BadCredentialsException.class,
          () ->
              provider.authenticate(new EmailCodeAuthenticationRequestToken(name, "000000", sent)));
    }
    assertThrows(
        TooManyEmailCodesException.class,
        () -> provider.authenticate(new EmailCodeAuthenticationRequestToken(name, "123456", sent)));
  }

  private AuthorizationResult signedIn(UserSignInMethods user, String... factors) {
    return managers(user).signedIn().authorize(() -> authentication(factors), null);
  }

  private static String firstMissing(FactorAuthorizationDecision decision) {
    List<RequiredFactorError> errors = decision.getFactorErrors();
    return errors.getFirst().getRequiredFactor().getAuthority();
  }

  private SignInAuthorizationManagers managers(UserSignInMethods user) {
    return new SignInAuthorizationManagers(id -> Optional.of(user), null);
  }

  private UserSignInMethods user(
      boolean admin, boolean hasPassword, boolean hasPasskey, boolean hasTotp) {
    return new UserSignInMethods(
        this.userId,
        admin,
        hasPassword,
        hasPasskey,
        hasTotp,
        true,
        false,
        new SessionState(0, null));
  }

  private Authentication authentication(String... factors) {
    return authentication(
        Arrays.stream(factors)
            .map(factor -> factor(factor, Instant.now()))
            .toArray(GrantedAuthority[]::new));
  }

  private Authentication authentication(GrantedAuthority... factors) {
    return UsernamePasswordAuthenticationToken.authenticated(
        this.userId.value().toString(), null, new ArrayList<>(List.of(factors)));
  }

  private static GrantedAuthority factor(String authority, Instant issuedAt) {
    return FactorGrantedAuthority.withAuthority(authority).issuedAt(issuedAt).build();
  }
}
