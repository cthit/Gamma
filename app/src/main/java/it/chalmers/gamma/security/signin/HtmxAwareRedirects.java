package it.chalmers.gamma.security.signin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;

public final class HtmxAwareRedirects {

  private HtmxAwareRedirects() {}

  public static boolean isHtmx(HttpServletRequest request) {
    return "true".equals(request.getHeader("HX-Request"));
  }

  private static boolean isBoosted(HttpServletRequest request) {
    return "true".equals(request.getHeader("HX-Boosted"));
  }

  public static void redirect(HttpServletRequest request, HttpServletResponse response, String url)
      throws IOException {
    if (isHtmx(request)) {
      response.setHeader("HX-Redirect", url);
      response.setStatus(HttpServletResponse.SC_OK);
    } else {
      response.sendRedirect(url);
    }
  }

  /**
   * Browsers fetch icons on their own, and those requests are denied like any page while signing
   * in. Saving one would send the user to the icon once signed in, so only documents are saved.
   * Spring's default request cache skips favicons for the same reason, but a custom cache doesn't
   * get that check.
   */
  private static boolean isPageLoad(HttpServletRequest request) {
    if (!"GET".equals(request.getMethod())) {
      return false;
    }
    if (isHtmx(request)) {
      return isBoosted(request);
    }
    String path = request.getRequestURI();
    String file = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
    if (file.startsWith("favicon.") || file.startsWith("apple-touch-icon")) {
      return false;
    }
    String destination = request.getHeader("Sec-Fetch-Dest");
    return destination == null || "document".equals(destination);
  }

  public static HttpSessionRequestCache requestCache() {
    RequestMatcher pageLoads = HtmxAwareRedirects::isPageLoad;
    HttpSessionRequestCache requestCache =
        new HttpSessionRequestCache() {
          @Override
          public void saveRequest(HttpServletRequest request, HttpServletResponse response) {
            // The saved headers are replayed, so a saved boosted request would get a fragment.
            // The saved page of an htmx request is a page load, whatever its XHR headers say.
            if (request instanceof PageLoad || pageLoads.matches(request)) {
              super.saveRequest(new WithoutHtmxHeaders(request), response);
            }
          }
        };
    requestCache.setMatchingRequestParameterName(null);
    return requestCache;
  }

  public static void saveCurrentPageOfHtmxRequest(
      HttpServletRequest request, HttpServletResponse response, RequestCache requestCache) {
    // Boosted GETs are already saved as their target URL by requestCache(). Boosted forms
    // (POST/PUT/DELETE) are not, so save their current page just like other htmx requests.
    if (!isHtmx(request) || (isBoosted(request) && "GET".equals(request.getMethod()))) {
      return;
    }

    String currentUrl = request.getHeader("HX-Current-URL");
    if (currentUrl == null) {
      return;
    }

    URI uri;
    try {
      uri = new URI(currentUrl);
    } catch (URISyntaxException e) {
      return;
    }

    if (uri.getRawPath() == null || !uri.getRawPath().startsWith("/")) {
      return;
    }

    requestCache.saveRequest(new PageLoad(request, uri), response);
  }

  private static class WithoutHtmxHeaders extends HttpServletRequestWrapper {

    private WithoutHtmxHeaders(HttpServletRequest request) {
      super(request);
    }

    /**
     * The htmx headers, and the fetch metadata of the XHR htmx sent. Replayed with a saved request,
     * {@code Sec-Fetch-Dest: empty} would stop it from being saved again at the next sign-in step.
     */
    private static boolean isHtmxHeader(String name) {
      return name.regionMatches(true, 0, "HX-", 0, 3)
          || name.regionMatches(true, 0, "Sec-Fetch-", 0, 10);
    }

    @Override
    public String getHeader(String name) {
      return isHtmxHeader(name) ? null : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
      return isHtmxHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
      return Collections.enumeration(
          Collections.list(super.getHeaderNames()).stream()
              .filter(name -> !isHtmxHeader(name))
              .toList());
    }
  }

  private static final class PageLoad extends WithoutHtmxHeaders {

    private final URI uri;

    private PageLoad(HttpServletRequest request, URI uri) {
      super(request);
      this.uri = uri;
    }

    @Override
    public String getMethod() {
      return "GET";
    }

    @Override
    public String getRequestURI() {
      return this.uri.getRawPath();
    }

    @Override
    public String getServletPath() {
      return this.uri.getPath();
    }

    @Override
    public String getPathInfo() {
      return null;
    }

    @Override
    public String getQueryString() {
      return this.uri.getRawQuery();
    }

    @Override
    public StringBuffer getRequestURL() {
      StringBuffer url = new StringBuffer();
      url.append(getScheme()).append("://").append(getServerName());
      int port = getServerPort();
      if (!(("http".equals(getScheme()) && port == 80)
          || ("https".equals(getScheme()) && port == 443))) {
        url.append(':').append(port);
      }
      url.append(getRequestURI());
      return url;
    }

    @Override
    public Map<String, String[]> getParameterMap() {
      return Map.of();
    }

    @Override
    public String getParameter(String name) {
      return null;
    }

    @Override
    public Enumeration<String> getParameterNames() {
      return Collections.emptyEnumeration();
    }

    @Override
    public String[] getParameterValues(String name) {
      return null;
    }
  }
}
