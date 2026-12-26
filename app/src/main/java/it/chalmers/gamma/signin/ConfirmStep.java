package it.chalmers.gamma.signin;

import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.platform.Refusal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * What to ask of someone who is signed in, or almost, and has to show again that it is them.
 *
 * <p>They come here when a factor is missing or too old. The page asks for the passkey or the
 * password, whichever they have. If only the code is missing, they go on to that step.
 */
@Service
class ConfirmStep {

  sealed interface Next {}

  record OtherStep(String location) implements Next {}

  /**
   * @param passkeyAdded they signed in with a password that their first passkey has replaced
   * @param adminNeedsPasskey an administrator signed in with a password, which is not enough
   * @param adminConfirmsPassword and has to enter it again before adding a passkey
   */
  record Question(
      String cid,
      SignInMethods methods,
      boolean passkeyAdded,
      boolean adminNeedsPasskey,
      boolean adminConfirmsPassword)
      implements Next {}

  private final Credentials credentials;
  private final Profiles profiles;

  ConfirmStep(Credentials credentials, Profiles profiles) {
    this.credentials = credentials;
    this.profiles = profiles;
  }

  Next next() {
    var user = SignInPages.whoSignsIn();
    var methods =
        this.credentials
            .methods(user)
            .filter(account -> !account.locked())
            .orElseThrow(Refusal::denied);
    var session = SecurityContextHolder.getContext().getAuthentication();
    boolean addsFirstPasskey = methods.admin() && !methods.hasPasskey();
    if (needsAppCode(session, methods, addsFirstPasskey)) return new OtherStep(SignInPages.TOTP);
    if (needsMailedCode(session, methods)) return new OtherStep(SignInPages.EMAIL);
    boolean onlyPassword = hasOnlyPassword(session);
    return new Question(
        this.profiles.find(user).orElseThrow(Refusal::denied).cid(),
        methods,
        onlyPassword && !methods.hasPassword() && methods.hasPasskey(),
        onlyPassword && methods.admin(),
        addsFirstPasskey && methods.hasPassword() && !Factor.PASSWORD.isRecentIn(session));
  }

  private static boolean needsAppCode(
      Authentication session, SignInMethods methods, boolean addsFirstPasskey) {
    if (addsFirstPasskey && methods.hasTotp() && Factor.PASSWORD.isRecentIn(session)) {
      return !Factor.TOTP.isRecentIn(session);
    }
    return lacksOnlyCode(session, methods)
        && methods.requirement(addsFirstPasskey) == SignInMethods.Requirement.PASSWORD_AND_TOTP;
  }

  private static boolean needsMailedCode(Authentication session, SignInMethods methods) {
    return lacksOnlyCode(session, methods)
        && methods.needsEmailCode()
        && !Factor.EMAIL.isShownIn(session);
  }

  /** They may also use a passkey instead of the code, if they have one. */
  private static boolean lacksOnlyCode(Authentication session, SignInMethods methods) {
    return hasOnlyPassword(session) && !methods.hasPasskey() && !Factor.TOTP.isShownIn(session);
  }

  private static boolean hasOnlyPassword(Authentication session) {
    return Factor.PASSWORD.isShownIn(session) && !Factor.PASSKEY.isShownIn(session);
  }
}
