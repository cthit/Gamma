package it.chalmers.gamma.app.common;

public class StaleDomainObjectException extends RuntimeException {

  public StaleDomainObjectException() {
    super("The object has been modified by someone else since it was loaded");
  }
}
