package it.chalmers.gamma.platform.rpc;

import jakarta.servlet.http.HttpServletRequest;

/** Where the web calls Gamma: {@code /rpc/<service>/<method>}. */
public final class RpcPath {

  public static final String PREFIX = "/rpc/";

  private RpcPath() {}

  /** The path that Spring uses to choose who answers, for any request. */
  public static String of(HttpServletRequest request) {
    String servletPath = request.getServletPath();
    String pathInfo = request.getPathInfo();
    return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
  }

  public static boolean isCall(HttpServletRequest request) {
    return of(request).startsWith(PREFIX);
  }

  /** False if the path was written in another way, with escapes or parameters. */
  static boolean isPlain(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
    if (uri == null || !uri.startsWith(contextPath + PREFIX)) return false;
    return uri.substring(contextPath.length()).equals(of(request));
  }
}
