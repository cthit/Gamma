package it.chalmers.gamma.people;

import it.chalmers.gamma.access.Caller;


public enum DirectoryVisibility {
  PUBLIC,
  ADMINISTRATOR;

  public static DirectoryVisibility forUser(Caller.Member caller) {
    return caller.isAdmin() ? ADMINISTRATOR : PUBLIC;
  }

  public boolean includesLockedAccounts() {
    return this == ADMINISTRATOR;
  }

  public boolean shows(boolean locked) {
    return !locked || includesLockedAccounts();
  }

  public boolean includesPostEmail() {
    return this == ADMINISTRATOR;
  }
}
