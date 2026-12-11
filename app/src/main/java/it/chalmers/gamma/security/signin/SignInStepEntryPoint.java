package it.chalmers.gamma.security.signin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Sends a request to a sign-in step. A page load is saved as the request to return to before it is
 * sent here, as any refused page load is. A call of the web interface is sent to the step with a
 * continuation to the page it was made from, which only loading the step follows (see {@link
 * PageRedirects#stepForRpc}): a call whose answer the browser doesn't follow, as the user has gone
 * elsewhere, never changes where a step that they did go to returns to.
 */
public class SignInStepEntryPoint implements AuthenticationEntryPoint {

  private final String url;

  public SignInStepEntryPoint(String url) {
    if (!PageRedirects.STEPS.contains(url)) {
      throw new IllegalArgumentException("Not a sign-in step that follows continuations: " + url);
    }
    this.url = url;
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    PageRedirects.redirect(
        request,
        response,
        PageRedirects.isRpc(request) ? PageRedirects.stepForRpc(request, this.url) : this.url);
  }
}
