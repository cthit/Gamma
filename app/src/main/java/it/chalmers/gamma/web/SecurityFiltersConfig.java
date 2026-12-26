package it.chalmers.gamma.web;

import static org.springframework.security.web.header.writers.ClearSiteDataHeaderWriter.Directive.CACHE;

import it.chalmers.gamma.clients.ApiKeyFilter;
import it.chalmers.gamma.clients.ApiKeys;
import it.chalmers.gamma.oauth.AuthorizationServer;
import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.platform.rpc.RpcPath;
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
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authorization.EnableMultiFactorAuthentication;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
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

/**
 * What Spring Security does with each request. The first chain that matches takes it:
 *
 * <ol>
 *   <li>clients that let people sign in (OAuth 2.0)
 *   <li>the public API, for services with an API key
 *   <li>images, for anyone
 *   <li>everything else: the pages, and the calls they make
 * </ol>
 */
@Configuration
@EnableMultiFactorAuthentication(authorities = {})
class SecurityFiltersConfig {

  private static final RequestMatcher IMAGES = new RegexRequestMatcher("^/images/[^?]+", null);

  /** Hands out the token that all other calls must send, so it can't ask for one itself. */
  private static final RequestMatcher GET_SESSION =
      PathPatternRequestMatcher.withDefaults()
          .matcher(HttpMethod.POST, RpcPath.PREFIX + "gamma.web.v1.SessionService/GetSession");

  static final RequestMatcher CHECKED_FOR_CSRF =
      new AndRequestMatcher(
          CsrfFilter.DEFAULT_CSRF_MATCHER, new NegatedRequestMatcher(GET_SESSION));

  @Order(1)
  @Bean
  SecurityFilterChain clientsThatLetPeopleSignIn(
      HttpSecurity http,
      AuthorizationServer authorizationServer,
      AuthorizationServerSettings settings,
      SignInAccess signIn,
      SignInSecurity signInSecurity)
      throws Exception {
    var oauth = new OAuth2AuthorizationServerConfigurer();
    http.securityMatcher(oauth.getEndpointsMatcher())
        .with(oauth, authorizationServer::configure)
        .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
        .addFilterAfter(new CallerFilter(signIn), SecurityContextHolderFilter.class)
        .authorizeHttpRequests(requests ->
            requests
                .requestMatchers(settings.getAuthorizationEndpoint())
                .access(signIn.signedInPerson())
                .anyRequest()
                .access(signIn.signedIn()))
        .exceptionHandling(exceptions -> {
          exceptions.defaultAuthenticationEntryPointFor(
              new LoginUrlAuthenticationEntryPoint("/login?authorizing"),
              new MediaTypeRequestMatcher(MediaType.TEXT_HTML));
          signInSecurity.sendToMissingStep(exceptions);
        });
    return http.build();
  }

  @Order(2)
  @Bean
  SecurityFilterChain publicApi(HttpSecurity http, ApiKeys apiKeys) throws Exception {
    http.securityMatcher(new RegexRequestMatcher("\\/api/.+", null))
        .addFilterBefore(new ApiKeyFilter(apiKeys), BasicAuthenticationFilter.class)
        .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable())
        .exceptionHandling(exceptions ->
            exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
    return http.build();
  }

  @Order(3)
  @Bean
  SecurityFilterChain images(HttpSecurity http) throws Exception {
    http.securityMatcher(IMAGES)
        .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable());
    return http.build();
  }

  @Order(4)
  @Bean
  SecurityFilterChain pagesAndTheirCalls(
      HttpSecurity http, SignInSecurity signInSecurity, SignInAccess signIn, RpcAccess calls)
      throws Exception {
    signInSecurity.signInWithPages(http);
    http.authorizeHttpRequests(
            requests -> {
              requests.requestMatchers(RpcPath.PREFIX + "**").access(calls);
              letInToPages(requests, signIn);
            })
        .logout(logout ->
            logout
                .deleteCookies(CookieConfig.SESSION_COOKIE)
                .addLogoutHandler(
                    new HeaderWriterLogoutHandler(new ClearSiteDataHeaderWriter(CACHE))))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .csrf(csrf ->
            csrf.csrfTokenRepository(new PageIssuedCsrfTokenRepository(CHECKED_FOR_CSRF))
                .csrfTokenRequestHandler(new XorCsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(GET_SESSION))
        .headers(headers ->
            headers.contentSecurityPolicy(
                policy -> policy.policyDirectives(SpaShell.CONTENT_SECURITY_POLICY)));
    return http.build();
  }

  /**
   * Who may open which page. The first line that matches decides.
   *
   * <p>The page itself holds no secrets, since its calls have rules of their own. This is what
   * sends people to the step they lack before they see the page.
   */
  private static void letInToPages(
      AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          requests,
      SignInAccess signIn) {
    requests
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
        .requestMatchers(HttpMethod.GET, "/login/email")
        .access(signIn.signingInWithEmail())
        .requestMatchers(HttpMethod.POST, "/login/email/resend")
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
        .access(signIn.signedIn());
  }
}
