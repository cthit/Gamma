package it.chalmers.gamma.app.apikey.domain;

import static it.chalmers.gamma.app.apikey.domain.ApiKeyScope.*;

import java.util.EnumSet;
import java.util.Set;

public enum ApiKeyScopeBundle {
  INFO(
      "info",
      "Directory info",
      "Read user profiles, super-groups, groups, and memberships for selected super-group types.",
      Set.of(PROFILES_READ, SUPER_GROUPS_READ, GROUPS_READ, MEMBERSHIPS_READ),
      true),
  ACCOUNT_SCAFFOLD(
      "account-scaffold",
      "Account provisioning",
      "Read the provisioning feed with private emails and locked accounts for selected super-group"
          + " types.",
      Set.of(ACCOUNTS_PROVISION),
      false),
  ALLOW_LIST(
      "allow-list",
      "Registration allowlist",
      "Add or remove CIDs on the registration allowlist.",
      Set.of(ALLOWLIST_WRITE),
      false);

  public static final Set<ApiKeyScope> CLIENT_DEFAULT_SCOPES =
      Set.copyOf(EnumSet.of(CLIENTS_SELF, SUPER_GROUPS_READ, GROUPS_READ));

  private final String id;
  private final String label;
  private final String description;
  private final Set<ApiKeyScope> scopes;
  private final boolean defaultRestrictSuperGroupTypes;

  ApiKeyScopeBundle(
      String id,
      String label,
      String description,
      Set<ApiKeyScope> scopes,
      boolean defaultRestrictSuperGroupTypes) {
    this.id = id;
    this.label = label;
    this.description = description;
    this.scopes = Set.copyOf(EnumSet.copyOf(scopes));
    this.defaultRestrictSuperGroupTypes = defaultRestrictSuperGroupTypes;
  }

  public String id() {
    return id;
  }

  public String label() {
    return label;
  }

  public String description() {
    return description;
  }

  public Set<ApiKeyScope> scopes() {
    return scopes;
  }

  public boolean defaultRestrictSuperGroupTypes() {
    return defaultRestrictSuperGroupTypes;
  }

  public boolean sensitive() {
    return scopes.stream().anyMatch(ApiKeyScope::sensitive);
  }
}
