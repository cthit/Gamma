package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.JdbcPasskeys;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcAccountSecurity;
import java.util.Set;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.webauthn.api.*;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationRequestToken;
import org.springframework.security.web.webauthn.management.*;
import org.springframework.transaction.support.TransactionTemplate;

class PasskeyAuthenticationTest extends PostgresTest {
  private final Bytes handle = Bytes.random();
  private final Bytes key = Bytes.random();
  private final Bytes fallback = Bytes.random();
  private JdbcPasskeys passkeys;
  private JdbcAccountSecurity accounts;

  @BeforeEach
  void enrollTwoPasskeys() {
    passkeys = new JdbcPasskeys(db);
    accounts = new JdbcAccountSecurity(db, null);
    db.update(
        "INSERT INTO user_entities(id,name,display_name) VALUES (?,?,'Alice')",
        handle.toBase64UrlString(),
        user.value().toString());
    db.update(
        """
        INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
        VALUES (?,?,'test',false,false,'Phone'),(?,?,'test',false,false,'Laptop')
        """,
        key.toBase64UrlString(),
        handle.toBase64UrlString(),
        fallback.toBase64UrlString(),
        handle.toBase64UrlString());
  }

  private AuthenticationProvider provider(Runnable verified) {
    var users = new JdbcPublicKeyCredentialUserEntityRepository(db);
    var operations =
        new Webauthn4JRelyingPartyOperations(
            users,
            new JdbcUserCredentialRepository(db),
            PublicKeyCredentialRpEntity.builder().id("gamma.test").name("Gamma").build(),
            Set.of("https://gamma.test")) {
          @Override
          public PublicKeyCredentialUserEntity authenticate(
              RelyingPartyAuthenticationRequest request) {
            var principal = users.findByUsername(user.value().toString());
            verified.run();
            return principal;
          }
        };
    return new FactorCheckedAtStartProvider(
        new PasskeyAuthenticationProvider(operations, passkeys), SignInFactors.PASSKEY);
  }

  private WebAuthnAuthenticationRequestToken assertion(Bytes credential, Bytes userHandle) {
    var options =
        PublicKeyCredentialRequestOptions.builder()
            .challenge(Bytes.random())
            .rpId("gamma.test")
            .build();
    var response =
        AuthenticatorAssertionResponse.builder()
            .authenticatorData(Bytes.random())
            .clientDataJSON(Bytes.random())
            .signature(Bytes.random())
            .userHandle(userHandle)
            .build();
    var assertion = PublicKeyCredential.<AuthenticatorAssertionResponse>builder();
    assertion.id(credential.toBase64UrlString());
    assertion.rawId(credential);
    assertion.type(PublicKeyCredentialType.PUBLIC_KEY);
    assertion.response(response);
    return new WebAuthnAuthenticationRequestToken(
        new RelyingPartyAuthenticationRequest(options, assertion.build()));
  }

  @Test
  void aCompletedAssertionIsBoundToItsOriginalGeneration() {
    var provider = provider(() -> {});
    var result = provider.authenticate(assertion(key, handle));
    assertFalse(SignInFactors.isRevoked(result, accounts.sessions(user)));
    accounts.revokeSessions(user);
    assertTrue(SignInFactors.isRevoked(result, accounts.sessions(user)));
  }

  @Test
  void revocationWithoutRemovingThePasskeyAlsoRejectsTheInFlightAssertion() {
    var provider = provider(() -> accounts.revokeSessions(user));
    assertThrows(
        BadCredentialsException.class, () -> provider.authenticate(assertion(key, handle)));
    assertTrue(passkeys.hasAny(user));
  }

  @Test
  void rejectsAnUnboundHandleAndALockedAccountBeforeVerification() {
    var provider = provider(() -> fail("Must not verify this assertion"));
    assertThrows(
        BadCredentialsException.class, () -> provider.authenticate(assertion(key, Bytes.random())));
    assertThrows(BadCredentialsException.class, () -> provider.authenticate(assertion(key, null)));
    accounts.setLocked(user, true);
    assertThrows(
        BadCredentialsException.class, () -> provider.authenticate(assertion(key, handle)));
  }

  @Test
  void removingTheVerifiedPasskeyBeforePrincipalLoadingCannotIssueANewSession() throws Exception {
    var verified = new CountDownLatch(1);
    var removed = new CountDownLatch(1);
    var provider =
        provider(() -> {
          verified.countDown();
          try {
            assertTrue(removed.await(10, TimeUnit.SECONDS));
          } catch (InterruptedException interrupted) {
            throw new AssertionError(interrupted);
          }
        });
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = pool.submit(() -> provider.authenticate(assertion(key, handle)));
      try {
        assertTrue(verified.await(10, TimeUnit.SECONDS));
        new TransactionTemplate(context.getBean(JdbcTransactionManager.class))
            .executeWithoutResult(status -> {
              accounts.lockSignInMethods(user);
              assertTrue(passkeys.delete(user, key.toBase64UrlString()));
              accounts.revokeSessions(user);
            });
      } finally {
        removed.countDown();
      }
      var failure = assertThrows(ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
      assertInstanceOf(BadCredentialsException.class, failure.getCause());
    }
    var next = provider.authenticate(assertion(fallback, handle));
    assertTrue(next.isAuthenticated());
    assertTrue(SignInFactors.has(next, SignInFactors.PASSKEY));
    assertFalse(SignInFactors.isRevoked(next, accounts.sessions(user)));
  }
}
