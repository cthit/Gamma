package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;

public record EmailChangedByAdmin(UserId userId, Email previousEmail) {}
