package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcErrors;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.RpcPath;
import it.chalmers.gamma.rpc.v1.Redirect;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

public final class PageRedirects {

  private PageRedirects() {}

  static void redirect(HttpServletRequest request, HttpServletResponse response, String url)
      throws IOException {
    if (RpcPath.isCall(request)) {
      RpcErrors.write(
          response,
          RpcCode.UNAUTHENTICATED,
          "Continue on another page",
          Redirect.newBuilder().setLocation(url).build());
    } else {
      response.sendRedirect(url);
    }
  }

  static void redirectToStep(HttpServletRequest request, HttpServletResponse response, String step)
      throws IOException {
    redirect(request, response, RpcPath.isCall(request) ? ReturnTo.after(step, request) : step);
  }

  static void reload(HttpServletResponse response, String page) throws IOException {
    RpcErrors.write(
        response,
        RpcCode.UNAUTHENTICATED,
        "Load the page again",
        Redirect.newBuilder().setLocation(page).setReload(true).build());
  }

  public static RpcException confirmSignIn() {
    return RpcException.redirect(ReturnTo.after(SignInPages.CONFIRM, RpcContext.request()));
  }
}
