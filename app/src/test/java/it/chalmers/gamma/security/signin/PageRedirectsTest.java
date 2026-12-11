package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;

class PageRedirectsTest {

  private final MockHttpSession session = new MockHttpSession();
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @Test
  void thePageACallWasMadeFromIsSavedAsAPageLoad() throws Exception {
    for (RequestCache cache :
        List.of(PageRedirects.requestCache(), new HttpSessionRequestCache())) {
      MockHttpServletRequest call = rpc("/me/security?tab=1");

      saveThroughContinuation(call, cache);

      SavedRequest saved = cache.getRequest(call, this.response);
      // Spring's own cache adds its "continue" parameter.
      assertTrue(saved.getRedirectUrl().startsWith("https://gamma.test/me/security?tab=1"));
      assertEquals("GET", saved.getMethod());
      assertWithoutCallHeaders(saved);
    }
  }

  /**
   * The web interface sends the page percent-encoded, as a header only carries Latin-1, and it is
   * saved as the browser had it, and loaded as such once the sign-in step is done.
   */
  @Test
  void anEncodedPageIsSavedAsItIs() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    MockHttpServletRequest call = rpc("/users/%E6%97%A5%E6%9C%AC?q=%C3%A5%20%22");

    saveThroughContinuation(call, cache);

    assertEquals(
        "https://gamma.test/users/%E6%97%A5%E6%9C%AC?q=%C3%A5%20%22",
        cache.getRequest(call, this.response).getRedirectUrl());
  }

  @Test
  void aCallItselfIsNeverSaved() {
    RequestCache cache = PageRedirects.requestCache();
    MockHttpServletRequest call = rpc("/me/security");

    cache.saveRequest(call, this.response);

    assertNull(cache.getRequest(call, this.response));
  }

  @Test
  void onlyAPageOfGammaItselfIsSavedForACall() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    for (String page :
        List.of(
            "https://evil.example/",
            "//evil.example/",
            "/\\evil.example",
            // The browser's path of these is //evil.example, another site once it is followed.
            "/.//evil.example/",
            "/%2E//evil.example/",
            "/me/..//evil.example/",
            "/rpc/gamma.web.v1.MeService/GetMe",
            "/%72pc/gamma.web.v1.MeService/GetMe",
            "/rp%63/gamma.web.v1.MeService/GetMe",
            "/me/%2e%2e/rpc/gamma.web.v1.MeService/GetMe",
            "/me/../rpc/gamma.web.v1.MeService/GetMe",
            "/me//..//rpc/gamma.web.v1.MeService/GetMe",
            "/me\nLocation: /evil",
            "")) {
      MockHttpServletRequest call = rpc(page);
      cache.saveRequest(page("/my-clients"), this.response);

      saveThroughContinuation(call, cache);

      // The step returns home instead.
      assertNull(cache.getRequest(call, this.response), page);
    }

    MockHttpServletRequest withoutPage = rpc("/me");
    withoutPage.removeHeader(PageRedirects.PAGE_HEADER);
    saveThroughContinuation(withoutPage, cache);
    assertNull(cache.getRequest(withoutPage, this.response));
  }

  /**
   * A call that needs a sign-in step saves nothing as it is answered: only loading the step with
   * the continuation of its answer does, so an answer that the browser doesn't follow, as the user
   * has gone elsewhere, never changes where a step they went to returns to.
   */
  @Test
  void aCallChangesWhereAStepReturnsToOnlyOnceItsStepIsLoaded() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    // The admin opens Admins, which needs the step, while a save of the edit page is under way.
    cache.saveRequest(page("/admins"), this.response);
    MockHttpServletRequest save = rpc("/users/1/edit");

    String location = PageRedirects.stepForRpc(save, "/login/confirm");

    assertTrue(location.startsWith("/login/confirm?return-to="), location);
    assertEquals(
        "https://gamma.test/admins", cache.getRequest(save, this.response).getRedirectUrl());

    // Had the browser followed it, the step would return to the edit page.
    MockHttpServletResponse followed = new MockHttpServletResponse();
    assertTrue(PageRedirects.followContinuation(page(location), followed, cache));
    assertEquals("/login/confirm", followed.getRedirectedUrl());
    assertEquals(
        "https://gamma.test/users/1/edit", cache.getRequest(save, this.response).getRedirectUrl());
  }

  @Test
  void aContinuationIsFollowedOnce() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    String location = PageRedirects.stepForRpc(rpc("/users/1/edit"), "/login/confirm");
    assertTrue(
        PageRedirects.followContinuation(page(location), new MockHttpServletResponse(), cache));
    cache.saveRequest(page("/admins"), this.response);

    assertTrue(
        PageRedirects.followContinuation(page(location), new MockHttpServletResponse(), cache));

    assertNull(cache.getRequest(page("/"), this.response));
  }

  @Test
  void aForgedOrUnknownContinuationReturnsHome() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    PageRedirects.stepForRpc(rpc("/users/1/edit"), "/login/confirm");
    for (String location :
        List.of(
            "/login/confirm?return-to=forged",
            "/login/confirm?return-to=",
            "/login/confirm?return-to=%2Fusers%2F1%2Fedit")) {
      cache.saveRequest(page("/admins"), this.response);
      MockHttpServletResponse followed = new MockHttpServletResponse();

      assertTrue(PageRedirects.followContinuation(page(location), followed, cache), location);

      assertNull(cache.getRequest(page("/"), this.response), location);
      assertEquals("/login/confirm", followed.getRedirectedUrl());
    }

    // Nor does another session know it.
    String location = PageRedirects.stepForRpc(rpc("/users/1/edit"), "/login/confirm");
    MockHttpServletRequest elsewhere = page(location);
    MockHttpSession other = new MockHttpSession();
    elsewhere.setSession(other);
    assertTrue(PageRedirects.followContinuation(elsewhere, new MockHttpServletResponse(), cache));
    assertNull(cache.getRequest(elsewhere, this.response));
  }

  @Test
  void onlyTheLatestContinuationsAreKept() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    String oldest = PageRedirects.stepForRpc(rpc("/users/1/edit"), "/login/confirm");
    for (int i = 0; i < PageRedirects.CONTINUATIONS_KEPT; i++) {
      PageRedirects.stepForRpc(rpc("/users/" + (i + 2)), "/login/confirm");
    }

    assertTrue(
        PageRedirects.followContinuation(page(oldest), new MockHttpServletResponse(), cache));

    assertNull(cache.getRequest(page("/"), this.response));
  }

  @Test
  void aStepKeepsItsOwnParametersAsItFollowsAContinuation() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    String location = PageRedirects.stepForRpc(rpc("/my-clients"), "/login");
    MockHttpServletResponse followed = new MockHttpServletResponse();

    assertTrue(
        PageRedirects.followContinuation(
            page(location.replace("?", "?authorizing&")), followed, cache));

    assertEquals("/login?authorizing", followed.getRedirectedUrl());
    assertEquals(
        "https://gamma.test/my-clients",
        cache.getRequest(page("/"), this.response).getRedirectUrl());
  }

  @Test
  void onlyASignInStepFollowsAContinuation() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    String location = PageRedirects.stepForRpc(rpc("/my-clients"), "/login/confirm");
    String id = location.substring(location.indexOf('=') + 1);
    for (String path : List.of("/", "/users", "//evil.example/login", "/login/confirm/x")) {
      MockHttpServletRequest request = page(path);
      request.setQueryString("return-to=" + id);
      request.setParameter("return-to", id);

      assertFalse(PageRedirects.followContinuation(request, this.response, cache), path);
    }
    MockHttpServletRequest posted = page(location);
    posted.setMethod("POST");
    assertFalse(PageRedirects.followContinuation(posted, this.response, cache));
    assertFalse(PageRedirects.followContinuation(page("/login/confirm"), this.response, cache));

    assertThrows(IllegalArgumentException.class, () -> new SignInStepEntryPoint("/elsewhere"));
  }

  /** What saving the page of {@code call} for a step did before: the browser follows the step. */
  private void saveThroughContinuation(MockHttpServletRequest call, RequestCache cache)
      throws Exception {
    String location = PageRedirects.stepForRpc(call, "/login/confirm");
    assertTrue(
        PageRedirects.followContinuation(page(location), new MockHttpServletResponse(), cache));
  }

  @Test
  void anEncodedPathOfACallIsACallToo() throws Exception {
    // Tomcat decodes the path before Spring Security and Spring MVC see it.
    MockHttpServletRequest call = rpc("/me");
    call.setRequestURI("/%72pc/gamma.web.v1.MeService/UpdatePassword");
    assertTrue(PageRedirects.isRpc(call));

    RequestCache cache = PageRedirects.requestCache();
    cache.saveRequest(call, this.response);
    assertNull(cache.getRequest(call, this.response));

    PageRedirects.redirect(call, this.response, "/login/confirm");
    assertNull(this.response.getRedirectedUrl());
    assertEquals(401, this.response.getStatus());
  }

  @Test
  void aPageLoadIsSavedWithoutItsFetchMetadata() {
    RequestCache cache = PageRedirects.requestCache();
    MockHttpServletRequest navigation = page("/my-clients");
    navigation.addHeader("sec-fetch-dest", "document");
    navigation.addHeader("sec-fetch-mode", "navigate");

    cache.saveRequest(navigation, this.response);

    SavedRequest saved = cache.getRequest(navigation, this.response);
    assertEquals("https://gamma.test/my-clients", saved.getRedirectUrl());
    assertTrue(saved.getHeaderValues("Sec-Fetch-Dest").isEmpty());
    assertEquals(List.of("sv"), saved.getHeaderValues("Accept-Language"));
  }

  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  @Test
  void aReplayedPageIsSavedAgainWhenTheNextSignInStepIsNeeded() throws Exception {
    RequestCache cache = PageRedirects.requestCache();
    MockHttpServletRequest navigation = page("/my-clients");
    navigation.addHeader("sec-fetch-dest", "document");
    MockHttpServletRequest call = rpc("/me/security");

    for (ThrowingRunnable save :
        List.<ThrowingRunnable>of(
            () -> cache.saveRequest(navigation, this.response),
            () -> saveThroughContinuation(call, cache))) {
      save.run();
      String url = cache.getRequest(navigation, this.response).getRedirectUrl();
      MockHttpServletRequest redirected = page(URI.create(url).getPath());
      redirected.addHeader("sec-fetch-dest", "document");

      HttpServletRequest replayed = cache.getMatchingRequest(redirected, this.response);
      assertNull(replayed.getHeader("Sec-Fetch-Dest"));
      cache.saveRequest(replayed, this.response);

      assertEquals(url, cache.getRequest(replayed, this.response).getRedirectUrl());
      cache.removeRequest(replayed, this.response);
    }
  }

  @Test
  void iconsTheBrowserFetchesOnItsOwnAreNotSaved() {
    RequestCache cache = PageRedirects.requestCache();
    for (String path : List.of("/favicon.ico", "/apple-touch-icon-precomposed.png")) {
      MockHttpServletRequest request = page(path);

      cache.saveRequest(request, this.response);

      assertNull(cache.getRequest(request, this.response), path);
    }

    MockHttpServletRequest image = page("/some-image");
    image.addHeader("sec-fetch-dest", "image");
    cache.saveRequest(image, this.response);
    assertNull(cache.getRequest(image, this.response));
  }

  @Test
  void aCallIsSentToTheNextStepWithAnErrorInsteadOfARedirect() throws Exception {
    MockHttpServletRequest call = rpc("/me");
    PageRedirects.redirect(call, this.response, "/login/confirm");

    assertEquals(401, this.response.getStatus());
    assertNull(this.response.getRedirectedUrl());
    assertTrue(this.response.getContentAsString().contains("unauthenticated"));

    MockHttpServletResponse pageResponse = new MockHttpServletResponse();
    PageRedirects.redirect(page("/me"), pageResponse, "/login/confirm");
    assertEquals("/login/confirm", pageResponse.getRedirectedUrl());
  }

  /** A page load of {@code location}, a path with its query, if it has one. */
  private MockHttpServletRequest page(String location) {
    int question = location.indexOf('?');
    String path = question < 0 ? location : location.substring(0, question);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    request.setServletPath(path);
    if (question >= 0) {
      String query = location.substring(question + 1);
      request.setQueryString(query);
      for (String parameter : query.split("&")) {
        String[] pair = parameter.split("=", 2);
        request.addParameter(
            URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
            pair.length < 2 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
      }
    }
    request.setScheme("https");
    request.setServerName("gamma.test");
    request.setServerPort(443);
    request.setSession(this.session);
    request.addHeader("accept-language", "sv");
    return request;
  }

  /** A call of the web interface, made from {@code page}. */
  private MockHttpServletRequest rpc(String page) {
    String path = "/rpc/gamma.web.v1.MeService/UpdatePassword";
    MockHttpServletRequest request = page(path);
    request.setMethod("POST");
    request.setServletPath(path);
    // HTTP/2 and most proxies send header names in lower case.
    request.addHeader("content-type", "application/json");
    request.addHeader("connect-protocol-version", "1");
    request.addHeader("sec-fetch-dest", "empty");
    request.addHeader("sec-fetch-site", "same-origin");
    request.addHeader(PageRedirects.PAGE_HEADER.toLowerCase(), page);
    return request;
  }

  private static void assertWithoutCallHeaders(SavedRequest saved) {
    for (String name :
        List.of(
            "Sec-Fetch-Dest",
            "Sec-Fetch-Site",
            "Connect-Protocol-Version",
            "Content-Type",
            PageRedirects.PAGE_HEADER)) {
      assertTrue(saved.getHeaderValues(name).isEmpty(), name);
    }
    assertEquals(List.of("sv"), saved.getHeaderValues("Accept-Language"));
  }
}
