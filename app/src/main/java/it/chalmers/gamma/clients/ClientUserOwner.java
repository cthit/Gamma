package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.UserId;

public record ClientUserOwner(UserId userId) implements ClientOwner {}
