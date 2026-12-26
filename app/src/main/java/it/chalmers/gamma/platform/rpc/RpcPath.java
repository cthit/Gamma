package it.chalmers.gamma.platform.rpc;

import jakarta.servlet.http.HttpServletRequest;

public final class RpcPath {

  public static final String PREFIX = "/rpc/";

  private RpcPath() {}

  public static String of(HttpServletRequest request) {
    String servletPath = request.getServletPath();
    String pathInfo = request.getPathInfo();
    return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
  }

  public static boolean isCall(HttpServletRequest request) {
    return of(request).startsWith(PREFIX);
  }

  static boolean isPlain(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
    if (uri == null || !uri.startsWith(contextPath + PREFIX)) return false;
    return uri.substring(contextPath.length()).equals(of(request));
  }
}
