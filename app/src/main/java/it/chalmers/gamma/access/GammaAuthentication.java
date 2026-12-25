package it.chalmers.gamma.access;

public sealed interface GammaAuthentication extends Actor
    permits ApiAuthentication,
        UserAuthentication,
        SigningInAuthentication,
        LocalRunnerAuthentication,
        SignInSetupAuthentication {}
