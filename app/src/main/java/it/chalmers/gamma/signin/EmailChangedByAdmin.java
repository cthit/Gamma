package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Email;

public record EmailChangedByAdmin(UserId userId, Email previousEmail) {}
