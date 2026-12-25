package it.chalmers.gamma.platform;

public class StaleDomainObjectException extends Refusal {

  public StaleDomainObjectException() {
    super(Kind.CHANGED, changed().getMessage());
  }
}
