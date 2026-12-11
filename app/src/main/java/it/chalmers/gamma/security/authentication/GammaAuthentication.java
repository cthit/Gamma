package it.chalmers.gamma.security.authentication;

/** Who is making a request, as Gamma sees it. */
public sealed interface GammaAuthentication
    permits ApiAuthentication,
        UserAuthentication,
        SigningInAuthentication,
        LocalRunnerAuthentication,
        SignInSetupAuthentication {}
