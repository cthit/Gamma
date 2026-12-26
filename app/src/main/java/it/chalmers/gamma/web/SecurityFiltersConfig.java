package it.chalmers.gamma.web;

import static org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter.Directive.CACHE;

import it.chalmers.gamma.clients.ApiAuthenticationFilter;
import it.chalmers.gamma.clients.ApiAuthenticationProvider;
import it.chalmers.gamma.clients.ApiKeyRepository;
import it.chalmers.gamma.clients.ClientRepository;
import it.chalmers.gamma.oauth.AuthorizationServerMetadataCustomizer;
import it.chalmers.gamma.oauth.ClaimsMapper;
import it.chalmers.gamma.oauth.TransactionalConsentProvider;
import it.chalmers.gamma.oauth.UserInfoMapper;
import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import it.chalmers.gamma.signin.CallerFilter;
import it.chalmers.gamma.signin.SignInAccess;
import it.chalmers.gamma.signin.SignInSecurity;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authorization.EnableMultiFactorAuthentication;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.HeaderWriterLogoutHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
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
      SignInAccess signIn,
      SignInSecurity signInSecurity,
      AuthorizationServerSettings authorizationServerSettings)
      throws Exception {
    OAuth2AuthorizationServerConfigurer authorizationServerConfigurer =
        new OAuth2AuthorizationServerConfigurer();

    http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher())
        .addFilterAfter(new CallerFilter(signIn), SecurityContextHolderFilter.class)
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
                .access(signIn.signedInPerson())
                .anyRequest()
                .access(signIn.signedIn()))
        .exceptionHandling(exceptions -> {
          exceptions.defaultAuthenticationEntryPointFor(
              new LoginUrlAuthenticationEntryPoint("/login?authorizing"),
              new MediaTypeRequestMatcher(MediaType.TEXT_HTML));
          signInSecurity.sendToMissingStep(exceptions);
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
      HttpSecurity http, SignInSecurity signInSecurity, SignInAccess signIn, RpcAccess rpcAccess)
      throws Exception {
    signInSecurity.signInWithPages(http);
    http.authorizeHttpRequests(authorize ->
            authorize
                .requestMatchers(RpcDispatcher.PATH + "**")
                .access(rpcAccess)
                .requestMatchers(
                    HttpMethod.GET,
                    "/assets/**",
                    "/img/**",
                    "/privacy",
                    "/user-agreement",
                    "/robots.txt",
                    "/error",
                    "/login",
                    "/login/recovery")
                .permitAll()
                .dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                // These check themselves, and answer with the page of the form and what was wrong.
                .requestMatchers(
                    HttpMethod.POST, "/login", "/login/totp", "/login/email", "/login/recovery")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/login/totp")
                .access(signIn.signingInWithTotp())
                .requestMatchers("/login/email", "/login/email/resend")
                .access(signIn.signingInWithEmail())
                .requestMatchers(HttpMethod.GET, "/login/confirm")
                .access(signIn.signingIn())
                .requestMatchers("/sign-in-setup/**")
                .access(signIn.settingUpSignIn())
                .requestMatchers(HttpMethod.POST, "/webauthn/register")
                .access(signIn.mayAddPasskey())
                .requestMatchers("/webauthn/register/**")
                .denyAll()
                .requestMatchers(HttpMethod.GET, "/me/security/**", "/admins", "/users/*/edit")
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
                .anyRequest()
                .access(signIn.signedIn()))
        .logout(logout ->
            logout
                .deleteCookies(CookieConfig.SESSION_COOKIE)
                .addLogoutHandler(
                    new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(CACHE))))
        .sessionManagement(sessionManagement ->
            sessionManagement.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .csrf(csrf ->
            csrf.csrfTokenRepository(new PageIssuedCsrfTokenRepository(checkedForCsrf()))
                .csrfTokenRequestHandler(new XorCsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(sessionRpc()))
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
}
