package it.chalmers.gamma.security.signin;

import org.springframework.security.core.AuthenticationException;

public class EmailCodeExpiredException extends AuthenticationException {

  public EmailCodeExpiredException() {
    super("The email code has expired, or none was sent");
  }
}
