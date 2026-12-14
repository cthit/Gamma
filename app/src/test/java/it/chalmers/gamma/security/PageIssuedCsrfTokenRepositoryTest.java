package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.FilterChain;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;

class PageIssuedCsrfTokenRepositoryTest {

  private static final String SESSION_RPC = "/rpc/gamma.web.v1.SessionService/GetSession";
  private static final String PEOPLE_RPC = "/rpc/gamma.web.v1.PeopleService/ListPeople";

  private final CsrfFilter filter = filter();

  @Test
  void aRequestRefusedForItsTokenLeavesTheSessionWithoutOne() throws Exception {
    MockHttpSession session = new MockHttpSession();

    assertEquals(403, send(PEOPLE_RPC, session, "left-over-from-an-older-session").status());

    assertFalse(Collections.list(session.getAttributeNames()).stream().anyMatch(this::isToken));
  }

  @Test
  void aRequestRefusedForItsTokenStartsNoSession() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", PEOPLE_RPC);
    request.addHeader("X-CSRF-TOKEN", "left-over-from-an-older-session");
    MockHttpServletResponse response = new MockHttpServletResponse();

    this.filter.doFilter(request, response, (req, res) -> {});

    assertEquals(403, response.getStatus());
    assertNull(request.getSession(false));
  }

  @Test
  void theTokenHandedToAPageStillSignsItInAfterAnOlderPageWasRefused() throws Exception {
    MockHttpSession session = new MockHttpSession();

    String handedToThePage = send(SESSION_RPC, session, null).token();
    assertNotNull(handedToThePage);
    assertEquals(403, send(PEOPLE_RPC, session, "left-over-from-an-older-session").status());

    Sent signIn = send("/login", session, handedToThePage);
    assertEquals(200, signIn.status());
    assertTrue(signIn.reached());
  }

  @Test
  void theSessionKeepsOneStoredTokenHoweverOftenAPageAsks() throws Exception {
    MockHttpSession session = new MockHttpSession();

    send(SESSION_RPC, session, null);
    Object stored = storedToken(session);
    send(SESSION_RPC, session, null);

    assertNotNull(stored);
    assertEquals(stored, storedToken(session));
  }

  @Test
  void aSignInStillClearsTheStoredToken() throws Exception {
    MockHttpSession session = new MockHttpSession();
    send(SESSION_RPC, session, null);
    assertNotNull(storedToken(session));
    MockHttpServletRequest signIn = new MockHttpServletRequest("POST", "/login");
    signIn.setSession(session);

    new PageIssuedCsrfTokenRepository(SecurityFiltersConfig.checkedForCsrf())
        .saveToken(null, signIn, new MockHttpServletResponse());

    assertNull(storedToken(session));
  }

  private Object storedToken(MockHttpSession session) {
    return Collections.list(session.getAttributeNames()).stream()
        .filter(this::isToken)
        .map(session::getAttribute)
        .map(token -> ((CsrfToken) token).getToken())
        .findFirst()
        .orElse(null);
  }

  private boolean isToken(String attribute) {
    return attribute.contains("CSRF_TOKEN");
  }

  private Sent send(String path, MockHttpSession session, String token) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
    request.setSession(session);
    if (token != null) {
      request.addHeader("X-CSRF-TOKEN", token);
    }
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> handed = new AtomicReference<>();
    FilterChain chain =
        (req, res) ->
            handed.set(((CsrfToken) req.getAttribute(CsrfToken.class.getName())).getToken());
    this.filter.doFilter(request, response, chain);
    return new Sent(response.getStatus(), handed.get());
  }

  private static CsrfFilter filter() {
    CsrfFilter filter =
        new CsrfFilter(new PageIssuedCsrfTokenRepository(SecurityFiltersConfig.checkedForCsrf()));
    filter.setRequireCsrfProtectionMatcher(SecurityFiltersConfig.checkedForCsrf());
    filter.setRequestHandler(new XorCsrfTokenRequestAttributeHandler());
    return filter;
  }

  private record Sent(int status, String token) {
    boolean reached() {
      return this.token != null;
    }
  }
}
