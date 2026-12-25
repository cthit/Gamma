package it.chalmers.gamma.testing;

import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.RecoverySettings;

public interface AccountStub extends UserRepository, CredentialRepository, RecoverySettings {}
