package it.chalmers.gamma.adapter.primary.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RpcOriginFilterTest {

  private static final String CALL = "/rpc/gamma.web.v1.SessionService/GetSession";

  private final RpcOriginFilter filter = new RpcOriginFilter("https://auth.chalmers.it");

  @Test
  void letsThroughCallsOfGammasOwnPages() throws Exception {
    MockFilterChain chain = new MockFilterChain();
    MockHttpServletResponse response = call(sameOrigin(), chain);

    assertNotNull(chain.getRequest());
    assertEquals("same-origin", response.getHeader("Cross-Origin-Resource-Policy"));
  }

  @Test
  void turnsAwayCallsFromOtherSites() throws Exception {
    MockHttpServletRequest request = sameOrigin();
    request.removeHeader("Origin");
    request.addHeader("Origin", "https://evil.example");
    request.removeHeader("Sec-Fetch-Site");
    request.addHeader("Sec-Fetch-Site", "cross-site");
    assertDenied(request, 403);
  }

  @Test
  void turnsAwayAnotherOriginEvenWhenTheBrowserSaysSameOrigin() throws Exception {
    MockHttpServletRequest request = sameOrigin();
    request.removeHeader("Origin");
    request.addHeader("Origin", "https://evil.example");
    assertEquals("same-origin", request.getHeader("Sec-Fetch-Site"));
    assertDenied(request, 403);
  }

  /**
   * Tomcat's filter mapping, Spring Security and Spring MVC all match the decoded path, so these
   * are calls of the API as much as {@code /rpc/} is.
   */
  @Test
  void checksCallsWithAnEncodedPath() throws Exception {
    for (String encoded :
        new String[] {
          "/%72pc/gamma.web.v1.SessionService/GetSession",
          "/rp%63/gamma.web.v1.SessionService/GetSession",
          "/rpc/gamma.web.v1.SessionService/Get%53ession",
        }) {
      MockHttpServletRequest crossSite = sameOrigin();
      crossSite.setRequestURI(encoded);
      crossSite.removeHeader("Origin");
      crossSite.addHeader("Origin", "https://evil.example");
      crossSite.removeHeader("Sec-Fetch-Site");
      crossSite.addHeader("Sec-Fetch-Site", "cross-site");
      MockHttpServletResponse denied = assertDenied(crossSite, 403);
      assertEquals("same-origin", denied.getHeader("Cross-Origin-Resource-Policy"));

      // Gamma's own pages never encode the path, so even from Gamma itself it is not a call.
      MockHttpServletRequest sameOrigin = sameOrigin();
      sameOrigin.setRequestURI(encoded);
      assertDenied(sameOrigin, 404);
    }
  }

  @Test
  void checksCallsWithPathParameters() throws Exception {
    MockHttpServletRequest request = sameOrigin();
    // Tomcat leaves path parameters out of the servlet path.
    request.setRequestURI("/rpc;x=y/gamma.web.v1.SessionService/GetSession");
    assertDenied(request, 404);
  }

  @Test
  void turnsAwayCallsFromOtherSubdomains() throws Exception {
    MockHttpServletRequest request = sameOrigin();
    request.removeHeader("Origin");
    request.addHeader("Origin", "https://other.chalmers.it");
    request.removeHeader("Sec-Fetch-Site");
    request.addHeader("Sec-Fetch-Site", "same-site");
    assertDenied(request, 403);
  }

  @Test
  void turnsAwayCallsWithoutFetchMetadataOrOrigin() throws Exception {
    MockHttpServletRequest withoutFetchSite = sameOrigin();
    withoutFetchSite.removeHeader("Sec-Fetch-Site");
    assertDenied(withoutFetchSite, 403);

    MockHttpServletRequest withoutOrigin = sameOrigin();
    withoutOrigin.removeHeader("Origin");
    assertDenied(withoutOrigin, 403);

    MockHttpServletRequest userInitiated = sameOrigin();
    userInitiated.removeHeader("Sec-Fetch-Site");
    userInitiated.addHeader("Sec-Fetch-Site", "none");
    assertDenied(userInitiated, 403);
  }

  @Test
  void turnsAwayAnOriginOnAnotherPortOrScheme() throws Exception {
    for (String origin :
        new String[] {"http://auth.chalmers.it", "https://auth.chalmers.it:8443"}) {
      MockHttpServletRequest request = sameOrigin();
      request.removeHeader("Origin");
      request.addHeader("Origin", origin);
      assertDenied(request, 403);
    }
  }

  @Test
  void needsTheConnectProtocolHeader() throws Exception {
    MockHttpServletRequest request = sameOrigin();
    request.removeHeader("Connect-Protocol-Version");
    assertDenied(request, 400);
  }

  @Test
  void answersOnlyPost() throws Exception {
    for (String method : new String[] {"GET", "OPTIONS", "PUT"}) {
      MockHttpServletRequest request = sameOrigin();
      request.setMethod(method);
      MockHttpServletResponse response = assertDenied(request, 405);
      assertEquals("POST", response.getHeader("Allow"));
      assertEquals("no-store", response.getHeader("Cache-Control"));
      assertEquals(
          "{\"code\":\"unimplemented\",\"message\":\"Calls must be POST\"}",
          response.getContentAsString());
      assertNull(response.getHeader("Access-Control-Allow-Origin"));
    }
  }

  @Test
  void leavesOtherUrlsAlone() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login");
    request.setServletPath("/login");
    request.addHeader("Sec-Fetch-Site", "cross-site");
    MockFilterChain chain = new MockFilterChain();
    filter.doFilter(request, new MockHttpServletResponse(), chain);
    assertNotNull(chain.getRequest());
  }

  @Test
  void findsTheOriginOfTheBaseUrl() {
    assertEquals("https://auth.chalmers.it", RpcOriginFilter.originOf("https://Auth.Chalmers.it/"));
    assertEquals(
        "https://auth.chalmers.it", RpcOriginFilter.originOf("https://auth.chalmers.it:443"));
    assertEquals("http://localhost:8081", RpcOriginFilter.originOf("http://localhost:8081"));
  }

  private MockHttpServletResponse assertDenied(MockHttpServletRequest request, int status)
      throws Exception {
    MockFilterChain chain = new MockFilterChain();
    MockHttpServletResponse response = call(request, chain);
    assertNull(chain.getRequest(), "the call must not get through");
    assertEquals(status, response.getStatus());
    return response;
  }

  private MockHttpServletResponse call(MockHttpServletRequest request, MockFilterChain chain)
      throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, chain);
    return response;
  }

  private static MockHttpServletRequest sameOrigin() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", CALL);
    request.setRequestURI(CALL);
    // As Tomcat decodes and normalises it, and DispatcherServlet is mapped to "/".
    request.setServletPath(CALL);
    request.addHeader("Origin", "https://auth.chalmers.it");
    request.addHeader("Sec-Fetch-Site", "same-origin");
    request.addHeader("Connect-Protocol-Version", "1");
    request.setContentType("application/proto");
    return request;
  }
}
