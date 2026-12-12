package it.chalmers.gamma.security;

import static org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter.Directive.CACHE;

import it.chalmers.gamma.adapter.primary.spa.SpaShell;
import it.chalmers.gamma.adapter.secondary.jpa.user.TrustedUserDetailsRepository;
import it.chalmers.gamma.adapter.secondary.jpa.user.UserJpaRepository;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.RecoveryKeyUse;
import it.chalmers.gamma.app.signin.TotpCodeLimit;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.security.api.ApiAuthenticationFilter;
import it.chalmers.gamma.security.api.ApiAuthenticationProvider;
import it.chalmers.gamma.security.oauth2.ClaimsMapper;
import it.chalmers.gamma.security.oauth2.UserInfoMapper;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationProvider;
import it.chalmers.gamma.security.signin.FactorCheckedAtStartProvider;
import it.chalmers.gamma.security.signin.PageRedirects;
import it.chalmers.gamma.security.signin.PasskeyConfig;
import it.chalmers.gamma.security.signin.PasskeyRegistrationConverter;
import it.chalmers.gamma.security.signin.PasskeyRegistrationOptionsGuardFilter;
import it.chalmers.gamma.security.signin.RecoveryKeyAuthenticationFilter;
import it.chalmers.gamma.security.signin.RecoveryKeyAuthenticationProvider;
import it.chalmers.gamma.security.signin.SignInAccessDeniedHandler;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.SignInRequirements;
import it.chalmers.gamma.security.signin.SignInSessionStrategy;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.SignInStepEntryPoint;
import it.chalmers.gamma.security.signin.StepContinuationFilter;
import it.chalmers.gamma.security.signin.TotpAuthenticationFilter;
import it.chalmers.gamma.security.signin.TotpAuthenticationProvider;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import it.chalmers.gamma.security.signin.UserBoundCreationOptionsRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.authorization.EnableMultiFactorAuthentication;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HeaderWriterLogoutHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationProvider;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;

@Configuration
@EnableMultiFactorAuthentication(authorities = {})
public class SecurityFiltersConfig {

  private static final String SESSION_RPC = "/rpc/gamma.web.v1.SessionService/GetSession";

  @Order(1)
  @Bean
  public SecurityFilterChain authorizationServerSecurityFilterChain(
      HttpSecurity http,
      UserInfoMapper userInfoMapper,
      SignInAuthorizationManagers signInAuthorizationManagers,
      AuthorizationServerSettings authorizationServerSettings,
      UserJpaRepository userJpaRepository,
      AdminRepository adminRepository)
      throws Exception {
    OAuth2AuthorizationServerConfigurer authorizationServerConfigurer =
        new OAuth2AuthorizationServerConfigurer();

    http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher())
        // The authorization endpoint uses the same session as the web interface. Check it here as
        // well, so that a user that has been locked can't authorize clients.
        .addFilterAfter(
            new UpdateUserPrincipalFilter(
                new TrustedUserDetailsRepository(userJpaRepository),
                adminRepository,
                signInAuthorizationManagers),
            SecurityContextHolderFilter.class)
        .with(
            authorizationServerConfigurer,
            authorizationServer ->
                authorizationServer
                    .authorizationServerMetadataEndpoint(metadataEndpoint ->
                        metadataEndpoint.authorizationServerMetadataCustomizer(
                            AuthorizationServerMetadataCustomizer::customize))
                    .authorizationEndpoint(authorizationEndpoint ->
                        authorizationEndpoint.consentPage("/oauth2/consent"))
                    .oidc(oidcConfigurer ->
                        oidcConfigurer
                            .providerConfigurationEndpoint(providerConfigurationEndpoint ->
                                providerConfigurationEndpoint.providerConfigurationCustomizer(
                                    AuthorizationServerMetadataCustomizer::customize))
                            .userInfoEndpoint(userInfo -> userInfo.userInfoMapper(userInfoMapper))))
        .authorizeHttpRequests(authorization ->
            authorization
                .requestMatchers(authorizationServerSettings.getAuthorizationEndpoint())
                .access(signInAuthorizationManagers.signedInUser())
                .anyRequest()
                .access(signInAuthorizationManagers.signedIn()))
        .exceptionHandling(exceptions -> {
          exceptions.defaultAuthenticationEntryPointFor(
              new LoginUrlAuthenticationEntryPoint("/login?authorizing"),
              new MediaTypeRequestMatcher(MediaType.TEXT_HTML));
          signInSteps(exceptions, signInAuthorizationManagers);
        })
        .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()));

    return http.build();
  }

  @Bean
  public AuthorizationServerSettings authorizationServerSettings() {
    return AuthorizationServerSettings.builder().oidcUserInfoEndpoint("/oauth2/userinfo").build();
  }

  @Bean
  public OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(ClaimsMapper claimsMapper) {
    return context -> {
      if (OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue())) {
        context
            .getClaims()
            .claims(claims ->
                claims.putAll(
                    claimsMapper.generateClaims(
                        context.getAuthorizedScopes().stream()
                            .map(scope -> "SCOPE_" + scope)
                            .toList(),
                        UserId.valueOf(context.getAuthorization().getPrincipalName()))));
      }
    };
  }

  @Order(2)
  @Bean
  SecurityFilterChain externalSecurityFilterChain(
      HttpSecurity http,
      ApiKeyRepository apiKeyRepository,
      ClientRepository clientRepository,
      PasswordEncoder passwordEncoder)
      throws Exception {

    ApiAuthenticationProvider apiAuthenticationProvider =
        new ApiAuthenticationProvider(apiKeyRepository, clientRepository, passwordEncoder);

    RegexRequestMatcher regexRequestMatcher = new RegexRequestMatcher("\\/api/.+", null);
    http.securityMatcher(regexRequestMatcher)
        .addFilterBefore(
            new ApiAuthenticationFilter(new ProviderManager(apiAuthenticationProvider)),
            BasicAuthenticationFilter.class)
        .authorizeHttpRequests(authorization -> authorization.anyRequest().authenticated())
        .sessionManagement(sessionManagement ->
            sessionManagement.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // Since only backends will call this
        .csrf(csrf -> csrf.disable())
        .exceptionHandling(config ->
            config.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
    return http.build();
  }

  /**
   * The images, and only them: a regular expression is matched against the path and the query, so
   * it must end the path with its slash, and the path must go on after it, or it would also take
   * {@code /imagesfoo}, {@code /images?x} and {@code /images/?x}, which are pages and must be
   * checked as such.
   */
  static final RequestMatcher IMAGES = new RegexRequestMatcher("^/images/[^?]+", null);

  @Order(3)
  @Bean
  SecurityFilterChain imagesSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher(IMAGES)
        .authorizeHttpRequests(authorization -> authorization.anyRequest().permitAll())
        .sessionManagement(sessionManagement ->
            sessionManagement.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable());
    return http.build();
  }

  /** Sets up the security for web interface */
  @Order(4)
  @Bean
  SecurityFilterChain webSecurityFilterChain(
      HttpSecurity http,
      PasswordEncoder passwordEncoder,
      UserJpaRepository userJpaRepository,
      UserRepository userRepository,
      AdminRepository adminRepository,
      TotpRepository totpRepository,
      RecoveryKeyUse recoveryKeyUse,
      ThrottlingService throttlingService,
      TotpCodeLimit totpCodeLimit,
      EmailSignInCodes emailSignInCodes,
      TrustedBrowsers trustedBrowsers,
      SignInRequirements signInRequirements,
      SignInAuthorizationManagers signIn,
      PublicKeyCredentialUserEntityRepository passkeyUsers,
      WebAuthnRelyingPartyOperations relyingPartyOperations)
      throws Exception {

    TrustedUserDetailsRepository trustedUserDetails =
        new TrustedUserDetailsRepository(userJpaRepository);

    DaoAuthenticationProvider userAuthenticationProvider =
        new DaoAuthenticationProvider(trustedUserDetails);
    userAuthenticationProvider.setPasswordEncoder(passwordEncoder);

    HttpSessionRequestCache requestCache = PageRedirects.requestCache();

    http.setSharedObject(
        UserDetailsService.class, PasskeyConfig.passkeyUserDetailsService(userJpaRepository));

    http.addFilterBefore(
            new LoginThrottlingFilter(throttlingService),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new TotpAuthenticationFilter(
                new ProviderManager(new TotpAuthenticationProvider(totpRepository, totpCodeLimit)),
                requestCache,
                signInRequirements),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new EmailCodeAuthenticationFilter(
                new ProviderManager(new EmailCodeAuthenticationProvider(emailSignInCodes)),
                requestCache,
                signInRequirements,
                trustedBrowsers),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new RecoveryKeyAuthenticationFilter(
                new ProviderManager(
                    new RecoveryKeyAuthenticationProvider(userRepository, recoveryKeyUse))),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new UpdateUserPrincipalFilter(trustedUserDetails, adminRepository, signIn),
            UsernamePasswordAuthenticationFilter.class)
        // A sign-in step that a call was sent to returns to the page the call was made from, once
        // the browser loads it (see PageRedirects.followContinuation).
        .addFilterBefore(new StepContinuationFilter(requestCache), AuthorizationFilter.class)
        // Runs inside ExceptionTranslationFilter, before Spring Security serves the options.
        .addFilterAfter(
            new PasskeyRegistrationOptionsGuardFilter(signIn), ExceptionTranslationFilter.class)
        .authorizeHttpRequests(authorize -> {
          RpcAccessRules.configure(authorize, signIn);
          authorize
              // The files of the web interface. Every page loads them, signed in or not.
              .requestMatchers(HttpMethod.GET, "/assets/**", "/img/**")
              .permitAll()
              // Who is signed in, and the CSRF token. Every page asks for it.
              .requestMatchers(HttpMethod.POST, SESSION_RPC)
              .permitAll()
              .requestMatchers(HttpMethod.GET, "/privacy", "/user-agreement")
              .permitAll()
              .requestMatchers(HttpMethod.GET, "/login")
              .permitAll()
              .requestMatchers(HttpMethod.POST, "/login")
              .permitAll()
              .requestMatchers(HttpMethod.GET, TotpAuthenticationFilter.URL)
              .access(signIn.signingInWithTotp())
              .requestMatchers(HttpMethod.GET, EmailCodeAuthenticationFilter.URL)
              .access(signIn.signingInWithEmail())
              .requestMatchers(HttpMethod.POST, EmailCodeAuthenticationFilter.RESEND_URL)
              .access(signIn.signingInWithEmail())
              .requestMatchers(HttpMethod.GET, "/login/confirm")
              .access(signIn.signingIn())
              .requestMatchers(HttpMethod.GET, RecoveryKeyAuthenticationFilter.URL)
              .permitAll()
              .requestMatchers(SignInSetupSessions.SETUP_URL, SignInSetupSessions.SETUP_URL + "/**")
              .access(signIn.settingUpSignIn())
              .requestMatchers(HttpMethod.POST, "/webauthn/register")
              .access(signIn.mayAddPasskey())
              .requestMatchers("/webauthn/register/**")
              .denyAll()
              // Pages whose calls need a recent sign-in ask for it when they are loaded, so the
              // step returns to the page rather than to a call of it.
              .requestMatchers(HttpMethod.GET, "/me/security", "/me/security/**")
              .access(signIn.recentlySignedIn())
              .requestMatchers(HttpMethod.GET, "/admins", "/users/*/edit")
              .access(signIn.recentlySignedIn())
              .requestMatchers(HttpMethod.GET, "/delete-your-account")
              .access(signIn.recentlySignedInIfPasswordless())
              // The pages of signing up and of a forgotten password. Their calls have rules of
              // their own, in RpcAccessRules.
              .requestMatchers(
                  HttpMethod.GET,
                  "/activate-cid",
                  "/email-sent",
                  "/register",
                  "/register/confirm-email",
                  "/forgot-password",
                  "/forgot-password/finalize")
              .anonymous()
              // Posted by the browser itself: the link of an admin's recovery, and a passkey made
              // from a reset link.
              .requestMatchers("/admin-recovery")
              .anonymous()
              .requestMatchers(HttpMethod.POST, "/forgot-password/finalize/passkey")
              .anonymous()
              .requestMatchers(HttpMethod.GET, "/robots.txt")
              .permitAll()
              // The error page must be reachable without logging in, otherwise errors
              // are turned into redirects to the login page.
              .dispatcherTypeMatchers(DispatcherType.ERROR)
              .permitAll()
              .requestMatchers(HttpMethod.GET, "/error")
              .permitAll()
              .anyRequest()
              .access(signIn.signedIn());
        })
        .formLogin(new LoginCustomizer(requestCache))
        .webAuthn(webAuthn ->
            webAuthn
                .disableDefaultRegistrationPage(true)
                .messageConverter(new PasskeyRegistrationConverter())
                .creationOptionsRepository(new UserBoundCreationOptionsRepository(passkeyUsers))
                .withObjectPostProcessor(
                    new ObjectPostProcessor<WebAuthnAuthenticationFilter>() {
                      @Override
                      public <O extends WebAuthnAuthenticationFilter> O postProcess(O filter) {
                        filter.setSessionAuthenticationStrategy(SignInSessionStrategy.create());
                        filter.setAuthenticationManager(
                            new ProviderManager(
                                new FactorCheckedAtStartProvider(
                                    new WebAuthnAuthenticationProvider(
                                        relyingPartyOperations,
                                        PasskeyConfig.passkeyUserDetailsService(userJpaRepository)),
                                    SignInFactors.PASSKEY)));
                        return filter;
                      }
                    }))
        // Clear-Site-Data "cookies" would also forget that the email code was entered in this
        // browser, so only the session cookie is deleted. Its session is invalidated as well.
        .logout(logout ->
            logout
                .deleteCookies(CookieConfig.SESSION_COOKIE)
                .addLogoutHandler(
                    new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(CACHE))))
        .authenticationProvider(
            new FactorCheckedAtStartProvider(userAuthenticationProvider, SignInFactors.PASSWORD))
        .sessionManagement(sessionManagement ->
            sessionManagement.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        // No CORS: no other site may read anything of Gamma's in a user's browser.
        // The web interface gets the CSRF token from GetSession, which changes nothing, and sends
        // it in the X-CSRF-TOKEN header with every call. Forms that the browser posts itself, such
        // as signing in, send it as the _csrf field. The token is kept in the session, so that
        // other sites, including sites on other subdomains of the same domain, can't set it.
        .csrf(csrf ->
            csrf.csrfTokenRequestHandler(new XorCsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(
                    PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SESSION_RPC)))
        .requestCache(cacheConfig -> cacheConfig.requestCache(requestCache))
        .exceptionHandling(exceptions -> {
          // Calls of the web interface get an error that makes it load the sign-in page, and the
          // page they were made from is returned to after signing in. Registered before the
          // login page of formLogin(), so it is chosen first.
          exceptions.defaultAuthenticationEntryPointFor(
              new SignInStepEntryPoint("/login"), PageRedirects::isRpc);
          signInSteps(exceptions, signIn);
        })
        // The page sets its policy itself, whichever chain takes it (see SpaShell). Every other
        // answer of this chain, such as a file of the build, gets it as well.
        .headers(headers ->
            headers.contentSecurityPolicy(
                csp -> csp.policyDirectives(SpaShell.CONTENT_SECURITY_POLICY)));

    return http.build();
  }

  /**
   * Sends a request that is refused for a missing sign-in factor to the step that adds it: the
   * authenticator app code, the email code, or the confirm step, which signs in again with a
   * passkey or password when that factor is missing or too old for the request. Page loads are
   * redirected to the step, and calls of the web interface get an error that makes it load the step
   * (see {@link SignInStepEntryPoint}). Any other refusal is handled by {@link
   * SignInAccessDeniedHandler}.
   */
  private static void signInSteps(
      ExceptionHandlingConfigurer<HttpSecurity> exceptions, SignInAuthorizationManagers signIn) {
    AuthenticationEntryPoint totp = new SignInStepEntryPoint(TotpAuthenticationFilter.URL);
    AuthenticationEntryPoint confirm = new SignInStepEntryPoint("/login/confirm");
    AuthenticationEntryPoint email = new SignInStepEntryPoint(EmailCodeAuthenticationFilter.URL);

    exceptions
        .defaultDeniedHandlerForMissingAuthority(
            entryPoint -> entryPoint.addEntryPointFor(totp, AnyRequestMatcher.INSTANCE),
            SignInFactors.TOTP)
        .defaultDeniedHandlerForMissingAuthority(
            entryPoint -> entryPoint.addEntryPointFor(email, AnyRequestMatcher.INSTANCE),
            SignInFactors.EMAIL)
        .defaultDeniedHandlerForMissingAuthority(
            entryPoint -> entryPoint.addEntryPointFor(confirm, AnyRequestMatcher.INSTANCE),
            SignInFactors.PASSKEY)
        .defaultDeniedHandlerForMissingAuthority(
            entryPoint -> entryPoint.addEntryPointFor(confirm, AnyRequestMatcher.INSTANCE),
            SignInFactors.PASSWORD)
        .defaultAccessDeniedHandlerFor(
            new SignInAccessDeniedHandler(signIn), AnyRequestMatcher.INSTANCE);
  }
}
