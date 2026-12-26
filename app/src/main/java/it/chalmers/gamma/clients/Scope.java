package it.chalmers.gamma.clients;

/**
 * What a client is told about the people who sign in to it. The names are stored, and in lower case
 * they are the scopes that the client asks for.
 */
public enum Scope {
  PROFILE,
  EMAIL
}
