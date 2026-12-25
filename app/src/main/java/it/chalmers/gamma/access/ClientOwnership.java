package it.chalmers.gamma.access;

public interface ClientOwnership {
  boolean owns(UserId user, ClientUid client);

  boolean ownsKey(UserId user, ApiKeyId key);

  boolean ownsAny(UserId user);
}
