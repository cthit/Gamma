package it.chalmers.gamma.app.apikey.domain;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

public enum ApiKeyScope {
  PROFILES_READ(
      "profiles:read",
      "Profiles (read)",
      "Read individual unlocked user profiles by ID.",
      false,
      false),
  DIRECTORY_READ(
      "directory:read",
      "Directory (read)",
      "List and enumerate the full unlocked user directory. Implies profiles:read.",
      true,
      false),
  SUPER_GROUPS_READ(
      "super-groups:read",
      "Super-groups (read)",
      "Read super-groups and super-group types.",
      false,
      false),
  GROUPS_READ(
      "groups:read", "Groups (read)", "Read groups (yearly terms) and posts.", false, false),
  MEMBERSHIPS_READ(
      "memberships:read",
      "Memberships (read)",
      "Read group and super-group memberships.",
      true,
      false),
  ALLOWLIST_WRITE(
      "allowlist:write",
      "Allowlist (write)",
      "Add or remove CIDs on the registration allowlist.",
      true,
      false),
  ACCOUNTS_PROVISION(
      "accounts:provision",
      "Account provisioning",
      "Read the provisioning feed including private emails, GDPR status, and locked accounts for"
          + " configured super-group types.",
      true,
      false),
  CLIENTS_SELF(
      "clients:self",
      "Client self-access",
      "Read users who approved this client, their memberships, and this client's authorities.",
      false,
      true);

  private static final Map<String, ApiKeyScope> BY_VALUE =
      Arrays.stream(values())
          .collect(Collectors.toUnmodifiableMap(ApiKeyScope::value, Function.identity()));

  private static final Set<ApiKeyScope> STANDALONE =
      Collections.unmodifiableSet(
          Arrays.stream(values())
              .filter(scope -> !scope.clientOnly)
              .collect(Collectors.toCollection(() -> EnumSet.noneOf(ApiKeyScope.class))));

  private final String value;
  private final String label;
  private final String description;
  private final boolean sensitive;
  private final boolean clientOnly;

  ApiKeyScope(
      String value, String label, String description, boolean sensitive, boolean clientOnly) {
    this.value = value;
    this.label = label;
    this.description = description;
    this.sensitive = sensitive;
    this.clientOnly = clientOnly;
  }

  public String value() {
    return value;
  }

  public String label() {
    return label;
  }

  public String description() {
    return description;
  }

  public boolean sensitive() {
    return sensitive;
  }

  public boolean clientOnly() {
    return clientOnly;
  }

  public Set<ApiKeyScope> impliedScopes() {
    return this == DIRECTORY_READ ? Set.of(PROFILES_READ) : Set.of();
  }

  public boolean grants(ApiKeyScope required) {
    return this == required || impliedScopes().contains(required);
  }

  public static boolean grants(Set<ApiKeyScope> held, ApiKeyScope required) {
    for (ApiKeyScope scope : held) {
      if (scope.grants(required)) {
        return true;
      }
    }
    return false;
  }

  public static boolean grantsAll(Set<ApiKeyScope> held, ApiKeyScope... required) {
    for (ApiKeyScope scope : required) {
      if (!grants(held, scope)) {
        return false;
      }
    }
    return true;
  }

  public static Optional<ApiKeyScope> findByValue(String value) {
    return Optional.ofNullable(BY_VALUE.get(value));
  }

  public static ApiKeyScope fromValue(String value) {
    ApiKeyScope scope = BY_VALUE.get(value);
    if (scope == null) {
      throw new IllegalArgumentException("Unknown API key scope: " + value);
    }
    return scope;
  }

  public static Set<ApiKeyScope> standaloneScopes() {
    return STANDALONE;
  }

  public static boolean usesDirectoryFilter(Set<ApiKeyScope> scopes) {
    return scopes.contains(SUPER_GROUPS_READ)
        || scopes.contains(GROUPS_READ)
        || scopes.contains(MEMBERSHIPS_READ);
  }

  public static boolean usesProvisionSettings(Set<ApiKeyScope> scopes) {
    return scopes.contains(ACCOUNTS_PROVISION);
  }
}
