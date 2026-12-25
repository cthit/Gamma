package it.chalmers.gamma.signin;

import org.springframework.security.core.AuthenticationException;

public class TooManyEmailCodesException extends AuthenticationException {

  public TooManyEmailCodesException() {
    super("Too many wrong email codes");
  }
}
