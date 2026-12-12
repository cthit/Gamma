package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.user.domain.UserId;

public record SignInChanged(UserId userId, String description) {}
