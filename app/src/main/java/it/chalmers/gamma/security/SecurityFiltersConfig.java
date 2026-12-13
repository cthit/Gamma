package it.chalmers.gamma.security;

import static org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter.Directive.CACHE;

import it.chalmers.gamma.adapter.primary.spa.SpaShell;
import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.PasskeyOwners;
import it.chalmers.gamma.app.signin.RecoveryKeyUse;
import it.chalmers.gamma.app.signin.SignInRequirements;
import it.chalmers.gamma.app.signin.TotpCodeLimit;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.AccountLookup;
import it.chalmers.gamma.security.api.ApiAuthenticationFilter;
import it.chalmers.gamma.security.api.ApiAuthenticationProvider;
import it.chalmers.gamma.security.oauth2.ClaimsMapper;
import it.chalmers.gamma.security.oauth2.TransactionalConsentProvider;
import it.chalmers.gamma.security.oauth2.UserInfoMapper;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationFilter;
import it.chalmers.gamma.security.signin.EmailCodeAuthenticationProvider;
import it.chalmers.gamma.security.signin.FactorCheckedAtStartProvider;
import it.chalmers.gamma.security.signin.PageRedirects;
import it.chalmers.gamma.security.signin.PasskeyAuthenticationProvider;
import it.chalmers.gamma.security.signin.PasskeyRegistrationConverter;
import it.chalmers.gamma.security.signin.PasskeyRegistrationOptionsGuardFilter;
import it.chalmers.gamma.security.signin.RecoveryKeyAuthenticationFilter;
import it.chalmers.gamma.security.signin.RecoveryKeyAuthenticationProvider;
import it.chalmers.gamma.security.signin.SignInAccessDeniedHandler;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.security.signin.SignInFactors;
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
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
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
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationFilter;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.transaction.support.TransactionOperations;

@Configuration
@EnableMultiFactorAuthentication(authorities = {})
public class SecurityFiltersConfig {

  private static final String SESSION_RPC = "/rpc/gamma.web.v1.SessionService/GetSession";

  @Order(1)
  @Bean
  public SecurityFilterChain authorizationServerSecurityFilterChain(
      HttpSecurity http,
      UserInfoMapper userInfoMapper,
      OAuth2AuthorizationService grants,
      TransactionOperations transactions,
      SignInAuthorizationManagers signInAuthorizationManagers,
      AuthorizationServerSettings authorizationServerSettings,
      AccountQueries accounts,
      AdminRepository adminRepository)
      throws Exception {
    OAuth2AuthorizationServerConfigurer authorizationServerConfigurer =
        new OAuth2AuthorizationServerConfigurer();

    http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher())
        .addFilterAfter(
            new UpdateUserPrincipalFilter(
                new TrustedUserDetailsRepository(accounts),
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
                        authorizationEndpoint
                            .consentPage("/oauth2/consent")
                            .authenticationProviders(providers ->
                                TransactionalConsentProvider.install(
                                    providers, transactions, grants)))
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
                        context.getAuthorization(), context.getAuthorizedScopes())));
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
        .csrf(csrf -> csrf.disable())
        .exceptionHandling(config ->
            config.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
    return http.build();
  }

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

  @Order(4)
  @Bean
  SecurityFilterChain webSecurityFilterChain(
      HttpSecurity http,
      PasswordEncoder passwordEncoder,
      AccountQueries accounts,
      AccountLookup accountLookup,
      AdminRepository adminRepository,
      TotpRepository totpRepository,
      RecoveryKeyUse recoveryKeyUse,
      ThrottlingService throttlingService,
      TotpCodeLimit totpCodeLimit,
      EmailSignInCodes emailSignInCodes,
      TrustedBrowsers trustedBrowsers,
      SignInRequirements signInRequirements,
      SignInAuthorizationManagers signIn,
      PasskeyOwners passkeyOwners,
      PublicKeyCredentialUserEntityRepository passkeyUsers,
      WebAuthnRelyingPartyOperations relyingPartyOperations)
      throws Exception {

    TrustedUserDetailsRepository trustedUserDetails = new TrustedUserDetailsRepository(accounts);

    DaoAuthenticationProvider userAuthenticationProvider =
        new DaoAuthenticationProvider(trustedUserDetails);
    userAuthenticationProvider.setPasswordEncoder(passwordEncoder);

    HttpSessionRequestCache requestCache = PageRedirects.requestCache();

    http.setSharedObject(UserDetailsService.class, trustedUserDetails);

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
                    new RecoveryKeyAuthenticationProvider(accountLookup, recoveryKeyUse))),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new UpdateUserPrincipalFilter(trustedUserDetails, adminRepository, signIn),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(new StepContinuationFilter(requestCache), AuthorizationFilter.class)
        .addFilterAfter(
            new PasskeyRegistrationOptionsGuardFilter(signIn), ExceptionTranslationFilter.class)
        .authorizeHttpRequests(authorize -> {
          RpcAccessRules.configure(authorize, signIn);
          authorize
              .requestMatchers(HttpMethod.GET, "/assets/**", "/img/**")
              .permitAll()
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
              .requestMatchers(HttpMethod.GET, "/me/security", "/me/security/**")
              .access(signIn.recentlySignedIn())
              .requestMatchers(HttpMethod.GET, "/admins", "/users/*/edit")
              .access(signIn.recentlySignedIn())
              .requestMatchers(HttpMethod.GET, "/delete-your-account")
              .access(signIn.recentlySignedInIfPasswordless())
              .requestMatchers(
                  HttpMethod.GET,
                  "/activate-cid",
                  "/email-sent",
                  "/register",
                  "/register/confirm-email",
                  "/forgot-password",
                  "/forgot-password/finalize")
              .anonymous()
              .requestMatchers("/admin-recovery")
              .anonymous()
              .requestMatchers(HttpMethod.POST, "/forgot-password/finalize/passkey")
              .anonymous()
              .requestMatchers(HttpMethod.GET, "/robots.txt")
              .permitAll()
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
                                    new PasskeyAuthenticationProvider(
                                        relyingPartyOperations, passkeyOwners),
                                    SignInFactors.PASSKEY)));
                        return filter;
                      }
                    }))
        .logout(logout ->
            logout
                .deleteCookies(CookieConfig.SESSION_COOKIE)
                .addLogoutHandler(
                    new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(CACHE))))
        .authenticationProvider(
            new FactorCheckedAtStartProvider(userAuthenticationProvider, SignInFactors.PASSWORD))
        .sessionManagement(sessionManagement ->
            sessionManagement.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .csrf(csrf ->
            csrf.csrfTokenRepository(new PageIssuedCsrfTokenRepository(checkedForCsrf()))
                .csrfTokenRequestHandler(new XorCsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(sessionRpc()))
        .requestCache(cacheConfig -> cacheConfig.requestCache(requestCache))
        .exceptionHandling(exceptions -> {
          exceptions.defaultAuthenticationEntryPointFor(
              new SignInStepEntryPoint("/login"), PageRedirects::isRpc);
          signInSteps(exceptions, signIn);
        })
        .headers(headers ->
            headers.contentSecurityPolicy(
                csp -> csp.policyDirectives(SpaShell.CONTENT_SECURITY_POLICY)));

    return http.build();
  }

  private static RequestMatcher sessionRpc() {
    return PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SESSION_RPC);
  }

  static RequestMatcher checkedForCsrf() {
    return new AndRequestMatcher(
        CsrfFilter.DEFAULT_CSRF_MATCHER, new NegatedRequestMatcher(sessionRpc()));
  }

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
