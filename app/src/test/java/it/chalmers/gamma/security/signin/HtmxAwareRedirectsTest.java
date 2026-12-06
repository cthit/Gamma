package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;

class HtmxAwareRedirectsTest {

  private final MockHttpSession session = new MockHttpSession();
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @Test
  void theCurrentPageOfAnHtmxRequestIsSavedWithoutHtmxHeaders() {
    for (RequestCache cache :
        List.of(HtmxAwareRedirects.requestCache(), new HttpSessionRequestCache())) {
      MockHttpServletRequest request = htmx("POST", "/me/edit-password");
      request.addHeader("hx-current-url", "https://gamma.test/me/security?tab=1");

      HtmxAwareRedirects.saveCurrentPageOfHtmxRequest(request, this.response, cache);

      SavedRequest saved = cache.getRequest(request, this.response);
      assertTrue(saved.getRedirectUrl().startsWith("https://gamma.test/me/security?tab=1"));
      assertEquals("GET", saved.getMethod());
      assertWithoutHtmxHeaders(saved);
    }
  }

  @Test
  void aBoostedPageLoadIsSavedWithoutHtmxHeaders() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    MockHttpServletRequest request = htmx("GET", "/my-clients");
    request.addHeader("hx-boosted", "true");

    cache.saveRequest(request, this.response);

    assertEquals(
        "https://gamma.test/my-clients", cache.getRequest(request, this.response).getRedirectUrl());
    assertWithoutHtmxHeaders(cache.getRequest(request, this.response));

    HttpServletRequest replayed = cache.getMatchingRequest(page("/my-clients"), this.response);
    assertNull(replayed.getHeader("HX-Request"));
    assertNull(replayed.getHeader("hx-boosted"));
    assertEquals("sv", replayed.getHeader("Accept-Language"));
  }

  @Test
  void aReplayedPageIsSavedAgainWhenTheNextSignInStepIsNeeded() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    MockHttpServletRequest boosted = htmx("GET", "/my-clients");
    boosted.addHeader("hx-boosted", "true");
    MockHttpServletRequest fromPage = htmx("POST", "/me/edit-password");
    fromPage.addHeader("hx-current-url", "https://gamma.test/me/security");

    for (Runnable save :
        List.<Runnable>of(
            () -> cache.saveRequest(boosted, this.response),
            () ->
                HtmxAwareRedirects.saveCurrentPageOfHtmxRequest(fromPage, this.response, cache))) {
      save.run();
      String url = cache.getRequest(boosted, this.response).getRedirectUrl();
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
  void htmxRequestsForFragmentsAreNotSaved() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    MockHttpServletRequest request = htmx("GET", "/me/edit-password");

    cache.saveRequest(request, this.response);

    assertNull(cache.getRequest(request, this.response));
  }

  @Test
  void iconsTheBrowserFetchesOnItsOwnAreNotSaved() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    for (String path : List.of("/favicon.ico", "/apple-touch-icon-precomposed.png")) {
      MockHttpServletRequest request = page(path);

      cache.saveRequest(request, this.response);

      assertNull(cache.getRequest(request, this.response), path);
    }

    MockHttpServletRequest image = page("/some-image");
    image.addHeader("sec-fetch-dest", "image");
    cache.saveRequest(image, this.response);
    assertNull(cache.getRequest(image, this.response));

    MockHttpServletRequest navigation = page("/my-clients");
    navigation.addHeader("sec-fetch-dest", "document");
    cache.saveRequest(navigation, this.response);
    assertEquals(
        "https://gamma.test/my-clients",
        cache.getRequest(navigation, this.response).getRedirectUrl());
  }

  @Test
  void theCurrentPageOfABoostedFormSubmitIsSavedWithoutHtmxHeaders() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    MockHttpServletRequest request = htmx("POST", "/me/security/totp");
    request.addHeader("hx-boosted", "true");
    request.addHeader("hx-current-url", "https://gamma.test/me/security/totp");

    cache.saveRequest(request, this.response);
    assertNull(cache.getRequest(request, this.response));

    HtmxAwareRedirects.saveCurrentPageOfHtmxRequest(request, this.response, cache);

    SavedRequest saved = cache.getRequest(request, this.response);
    assertEquals("https://gamma.test/me/security/totp", saved.getRedirectUrl());
    assertEquals("GET", saved.getMethod());
    assertWithoutHtmxHeaders(saved);
  }

  @Test
  void aBoostedPageLoadKeepsItsTargetUrlInsteadOfCurrentUrl() {
    RequestCache cache = HtmxAwareRedirects.requestCache();
    MockHttpServletRequest request = htmx("GET", "/my-clients");
    request.addHeader("hx-boosted", "true");
    request.addHeader("hx-current-url", "https://gamma.test/");

    cache.saveRequest(request, this.response);
    HtmxAwareRedirects.saveCurrentPageOfHtmxRequest(request, this.response, cache);

    assertEquals(
        "https://gamma.test/my-clients", cache.getRequest(request, this.response).getRedirectUrl());
  }

  private MockHttpServletRequest page(String path) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    request.setScheme("https");
    request.setServerName("gamma.test");
    request.setServerPort(443);
    request.setSession(this.session);
    request.addHeader("accept-language", "sv");
    return request;
  }

  private MockHttpServletRequest htmx(String method, String path) {
    MockHttpServletRequest request = page(path);
    request.setMethod(method);
    // HTTP/2 and most proxies send header names in lower case.
    request.addHeader("hx-request", "true");
    request.addHeader("hx-target", "main");
    // Browsers send this on every XHR, which htmx uses.
    request.addHeader("sec-fetch-dest", "empty");
    return request;
  }

  private static void assertWithoutHtmxHeaders(SavedRequest saved) {
    assertTrue(
        saved.getHeaderNames().stream().noneMatch(name -> name.regionMatches(true, 0, "hx-", 0, 3)),
        saved.getHeaderNames().toString());
    assertTrue(saved.getHeaderValues("HX-Request").isEmpty());
    assertEquals(List.of("sv"), saved.getHeaderValues("Accept-Language"));
  }
}
