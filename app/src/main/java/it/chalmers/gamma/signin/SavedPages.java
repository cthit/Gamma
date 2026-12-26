package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.rpc.RpcPath;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

final class SavedPages extends HttpSessionRequestCache {

  static final String PAGE_HEADER = "X-Gamma-Page";

  SavedPages() {
    setMatchingRequestParameterName(null);
  }

  @Override
  public void saveRequest(HttpServletRequest request, HttpServletResponse response) {
    if (isPageLoad(request)) super.saveRequest(new WithoutFetchMetadata(request), response);
  }

  @Override
  public @Nullable HttpServletRequest getMatchingRequest(
      HttpServletRequest request, HttpServletResponse response) {
    return "GET".equals(request.getMethod()) ? super.getMatchingRequest(request, response) : null;
  }

  void save(URI page, HttpServletRequest request, HttpServletResponse response) {
    super.saveRequest(new PageLoad(page, request), response);
  }

  private static boolean isPageLoad(HttpServletRequest request) {
    if (!"GET".equals(request.getMethod()) || RpcPath.isCall(request)) return false;
    String path = request.getRequestURI();
    String file = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
    if (file.startsWith("favicon.") || file.startsWith("apple-touch-icon")) return false;
    String purpose = request.getHeader("Sec-Fetch-Dest");
    return purpose == null || "document".equals(purpose);
  }

  private static class WithoutFetchMetadata extends HttpServletRequestWrapper {

    private WithoutFetchMetadata(HttpServletRequest request) {
      super(request);
    }

    private static boolean isHidden(String name) {
      return name.regionMatches(true, 0, "Sec-Fetch-", 0, 10)
          || name.equalsIgnoreCase(PAGE_HEADER)
          || name.equalsIgnoreCase("Connect-Protocol-Version")
          || name.equalsIgnoreCase("Content-Type");
    }

    @Override
    public String getHeader(String name) {
      return isHidden(name) ? null : super.getHeader(name);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
      return isHidden(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
    }

    @Override
    public Enumeration<String> getHeaderNames() {
      return Collections.enumeration(
          Collections.list(super.getHeaderNames()).stream()
              .filter(name -> !isHidden(name))
              .toList());
    }
  }

  private static final class PageLoad extends WithoutFetchMetadata {

    private final URI page;

    private PageLoad(URI page, HttpServletRequest request) {
      super(request);
      this.page = page;
    }

    @Override
    public String getMethod() {
      return "GET";
    }

    @Override
    public String getRequestURI() {
      return this.page.getRawPath();
    }

    @Override
    public String getServletPath() {
      return this.page.getPath();
    }

    @Override
    public String getPathInfo() {
      return null;
    }

    @Override
    public String getQueryString() {
      return this.page.getRawQuery();
    }

    @Override
    public StringBuffer getRequestURL() {
      int port = getServerPort();
      boolean defaultPort =
          (getScheme().equals("http") && port == 80)
              || (getScheme().equals("https") && port == 443);
      return new StringBuffer()
          .append(getScheme())
          .append("://")
          .append(getServerName())
          .append(defaultPort ? "" : ":" + port)
          .append(getRequestURI());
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
