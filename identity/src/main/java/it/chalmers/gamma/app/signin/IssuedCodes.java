package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;

public interface IssuedCodes {

  SentCode issue(String scope, SentCode candidate);
}
