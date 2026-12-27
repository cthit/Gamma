package it.chalmers.gamma.access;

import it.chalmers.gamma.platform.Refusal;
import java.util.Objects;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public sealed interface Caller {

  record Nobody() implements Caller {}

  record SigningIn(UserId userId) implements Caller {
    public SigningIn {
      Objects.requireNonNull(userId);
    }
  }

  sealed interface SettingUp extends Caller permits SignInSetupAuthentication {}

  record Member(UserId userId, boolean isAdmin) implements Caller {
    public Member {
      Objects.requireNonNull(userId);
    }
  }

  record Service(ApiKeyId keyId, ApiKeyType keyType, Optional<ClientUid> client)
      implements Caller {}

  record Gamma() implements Caller {}

  static Caller current() {
    return of(SecurityContextHolder.getContext().getAuthentication());
  }

  static Caller of(Authentication authentication) {
    if (authentication == null || !authentication.isAuthenticated()) return new Nobody();
    if (authentication.getPrincipal() instanceof Caller caller) return caller;
    return authentication.getDetails() instanceof Caller caller ? caller : new Nobody();
  }

  static Member member() {
    if (current() instanceof Member member) return member;
    throw Refusal.denied();
  }

  static UserId me() {
    return member().userId();
  }

  static boolean isMe(UserId user) {
    return current() instanceof Member member && member.userId().equals(user);
  }

  static boolean isAdmin() {
    return current() instanceof Member member && member.isAdmin();
  }

  static Service service(ApiKeyType type) {
    if (current() instanceof Service service && service.keyType() == type) return service;
    throw Refusal.denied();
  }

  static ClientUid client() {
    return service(ApiKeyType.CLIENT).client().orElseThrow(Refusal::denied);
  }

  static SignInSetupAuthentication setup() {
    if (current() instanceof SignInSetupAuthentication setup && !setup.isExpired()) return setup;
    throw Refusal.denied();
  }
}
