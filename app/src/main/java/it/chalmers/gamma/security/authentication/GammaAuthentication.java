package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;

/** Who is making a request, as Gamma sees it. */
public sealed interface GammaAuthentication extends Actor
    permits ApiAuthentication,
        UserAuthentication,
        SigningInAuthentication,
        LocalRunnerAuthentication,
        SignInSetupAuthentication {}
