package it.chalmers.gamma.signin;

import it.chalmers.gamma.signin.EmailSignInCodes.SentCode;

public interface IssuedCodes {

  SentCode issue(String scope, SentCode candidate);
}
