package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;

public record SignInChanged(UserId userId, String description) {}
