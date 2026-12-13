package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.authentication.Actor;

public enum DirectoryVisibility {
  PUBLIC,
  ADMINISTRATOR;

  public static DirectoryVisibility forUser(Actor.SignedIn caller) {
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
