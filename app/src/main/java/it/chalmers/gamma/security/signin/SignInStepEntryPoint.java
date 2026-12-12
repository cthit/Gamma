package it.chalmers.gamma.security.signin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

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
