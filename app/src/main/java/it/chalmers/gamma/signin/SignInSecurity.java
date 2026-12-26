package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import java.util.List;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.config.annotation.web.configurers.FormLoginConfigurer;
import org.springframework.security.config.annotation.web.configurers.WebAuthnConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.stereotype.Component;

/** Sets Spring Security up for signing in to Gamma. */
@Component
public class SignInSecurity {

  private final SignInAccess access;
  private final SignInSessions sessions;
  private final Credentials credentials;
  private final PasswordEncoder passwords;
  private final Passkeys passkeys;
  private final PublicKeyCredentialUserEntityRepository passkeyUsers;
  private final WebAuthnRelyingPartyOperations signatures;
  private final DailyCounters counters;

  SignInSecurity(
      SignInAccess access,
      SignInSessions sessions,
      Credentials credentials,
      PasswordEncoder passwords,
      Passkeys passkeys,
      PublicKeyCredentialUserEntityRepository passkeyUsers,
      WebAuthnRelyingPartyOperations signatures,
      DailyCounters counters) {
    this.access = access;
    this.sessions = sessions;
    this.credentials = credentials;
    this.passwords = passwords;
    this.passkeys = passkeys;
    this.passkeyUsers = passkeyUsers;
    this.signatures = signatures;
    this.counters = counters;
  }

  /** For the pages, where people sign in with a password or a passkey. */
  public void signInWithPages(HttpSecurity http) throws Exception {
    var savedPages = new SavedPages();
    http.setSharedObject(UserDetailsService.class, this::passwordOf);
    http.authenticationProvider(password())
        .formLogin(form -> passwordForm(form, savedPages))
        .webAuthn(this::passkeys)
        .requestCache(cache -> cache.requestCache(savedPages))
        .addFilterAfter(new CallerFilter(this.access), CsrfFilter.class)
        .addFilterBefore(
            new LoginThrottlingFilter(this.counters), UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new PasskeyOptionsAccessFilter(this.access), ExceptionTranslationFilter.class)
        .addFilterBefore(new ReturnTo(savedPages), AuthorizationFilter.class)
        .exceptionHandling(exceptions -> {
          exceptions.defaultAuthenticationEntryPointFor(
              sendTo(SignInPages.LOGIN), RpcDispatcher::isCall);
          sendToMissingStep(exceptions);
        });
  }

  /** Where someone goes who is signed in, but not far enough or too long ago for what they ask. */
  public void sendToMissingStep(ExceptionHandlingConfigurer<HttpSecurity> exceptions) {
    whenMissing(Factor.TOTP, SignInPages.TOTP, exceptions);
    whenMissing(Factor.EMAIL, SignInPages.EMAIL, exceptions);
    whenMissing(Factor.PASSKEY, SignInPages.CONFIRM, exceptions);
    whenMissing(Factor.PASSWORD, SignInPages.CONFIRM, exceptions);
    exceptions.defaultAccessDeniedHandlerFor(
        new SignInAccessDeniedHandler(this.access, this.sessions), AnyRequestMatcher.INSTANCE);
  }

  private static void whenMissing(
      Factor factor, String step, ExceptionHandlingConfigurer<HttpSecurity> exceptions) {
    exceptions.defaultDeniedHandlerForMissingAuthority(
        entryPoint -> entryPoint.addEntryPointFor(sendTo(step), AnyRequestMatcher.INSTANCE),
        factor.authority());
  }

  private static AuthenticationEntryPoint sendTo(String step) {
    return (request, response, reason) -> PageRedirects.redirectToStep(request, response, step);
  }

  private void passwordForm(FormLoginConfigurer<HttpSecurity> form, SavedPages savedPages) {
    var toSavedPage = new SavedRequestAwareAuthenticationSuccessHandler();
    toSavedPage.setRequestCache(savedPages);
    form.loginPage(SignInPages.LOGIN)
        .successHandler(toSavedPage)
        .failureHandler((request, response, reason) -> {
          boolean isConfirming = request.getParameter(SignInPages.CONFIRMING) != null;
          response.sendRedirect(
              (isConfirming ? SignInPages.CONFIRM : SignInPages.LOGIN) + "?error");
        });
  }

  private AuthenticationProvider password() {
    var check = new DaoAuthenticationProvider(this::passwordOf);
    check.setPasswordEncoder(this.passwords);
    return new FactorShownAtStart(Factor.PASSWORD, check);
  }

  private UserDetails passwordOf(String cidOrEmail) {
    var login =
        this.credentials
            .login(cidOrEmail)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    if (login.password() == null) throw new UsernameNotFoundException("User has no password");
    return User.withUsername(login.user().value().toString())
        .password(login.password())
        .accountLocked(login.locked())
        .authorities(List.of(SessionGeneration.of(login.generation())))
        .build();
  }

  private void passkeys(WebAuthnConfigurer<HttpSecurity> webAuthn) {
    webAuthn
        .disableDefaultRegistrationPage(true)
        .messageConverter(new PasskeyRegistrationConverter())
        .creationOptionsRepository(new PasskeyOptionsOfUser(this.passkeyUsers))
        .withObjectPostProcessor(
            new ObjectPostProcessor<WebAuthnAuthenticationFilter>() {
              @Override
              public <F extends WebAuthnAuthenticationFilter> F postProcess(F filter) {
                filter.setSessionAuthenticationStrategy(SignInSessions.renewal());
                filter.setAuthenticationManager(
                    new ProviderManager(
                        new FactorShownAtStart(
                            Factor.PASSKEY,
                            new PasskeyAuthenticationProvider(signatures, passkeys))));
                return filter;
              }
            });
  }
}
