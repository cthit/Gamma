package it.chalmers.gamma.access;

/** What an API key is for, and so which part of the public API it can call. */
public enum ApiKeyType {
  CLIENT,
  ACCOUNT_SCAFFOLD,
  INFO,
  ALLOW_LIST
}
