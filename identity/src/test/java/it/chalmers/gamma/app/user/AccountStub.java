package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.UserRepository;

public interface AccountStub extends UserRepository, CredentialRepository, RecoverySettings {}
