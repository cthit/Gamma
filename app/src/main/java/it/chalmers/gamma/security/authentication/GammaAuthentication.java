package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.authentication.Actor;

public sealed interface GammaAuthentication extends Actor
    permits ApiAuthentication,
        UserAuthentication,
        SigningInAuthentication,
        LocalRunnerAuthentication,
        SignInSetupAuthentication {}
