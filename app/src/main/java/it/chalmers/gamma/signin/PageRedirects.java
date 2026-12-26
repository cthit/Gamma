package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcDispatcher;
import it.chalmers.gamma.platform.rpc.RpcErrors;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.Redirect;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * Sends the browser to another page.
 *
 * <p>A script that makes a call can't be redirected. It gets an error that says where to go.
 */
public final class PageRedirects {

  private PageRedirects() {}

  static void redirect(HttpServletRequest request, HttpServletResponse response, String url)
      throws IOException {
    if (RpcDispatcher.isCall(request)) {
      RpcErrors.write(
          response,
          RpcCode.UNAUTHENTICATED,
          "Continue on another page",
          Redirect.newBuilder().setLocation(url).build());
    } else {
      response.sendRedirect(url);
    }
  }

  /** To a step of signing in, and then back to the page they are on. */
  static void redirectToStep(HttpServletRequest request, HttpServletResponse response, String step)
      throws IOException {
    redirect(
        request, response, RpcDispatcher.isCall(request) ? ReturnTo.after(step, request) : step);
  }

  /** The page then gets a new CSRF token. */
  static void reload(HttpServletResponse response, String page) throws IOException {
    RpcErrors.write(
        response,
        RpcCode.UNAUTHENTICATED,
        "Load the page again",
        Redirect.newBuilder().setLocation(page).setReload(true).build());
  }

  /** Sends the caller to confirm that it is them, and then back to the page they are on. */
  public static RpcException confirmSignIn() {
    return RpcException.redirect(ReturnTo.after(SignInPages.CONFIRM, RpcContext.request()));
  }
}
