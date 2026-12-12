package it.chalmers.gamma.app.supergroup.domain;

import java.util.List;
import java.util.Optional;

public interface SuperGroupRepository {

  void save(SuperGroup superGroup)
      throws NameAlreadyExistsRuntimeException, TypeNotFoundRuntimeException;

  /**
   * Deletes a super group, unless something still uses it. Clients that are restricted to it and
   * other super groups lose it from their restriction.
   */
  void delete(SuperGroupId superGroupId)
      throws SuperGroupNotFoundException, SuperGroupIsUsedException;

  List<SuperGroup> getAll();

  List<SuperGroup> getAllByType(SuperGroupType superGroupType);

  Optional<SuperGroup> get(SuperGroupId superGroupId);

  class SuperGroupAlreadyExistsException extends Exception {}

  class SuperGroupNotFoundException extends Exception {}

  /** What keeps a super group from being deleted. */
  enum SuperGroupUsage {
    /** It has groups. */
    GROUPS,
    /** Authorities of clients are given to its members. */
    CLIENT_AUTHORITIES,
    /**
     * It is the only super group whose members may sign in to a client. Without it the client would
     * have no restriction left, and everyone could sign in to it.
     */
    ONLY_CLIENT_RESTRICTION
  }

  class SuperGroupIsUsedException extends Exception {
    private final SuperGroupUsage usage;

    public SuperGroupIsUsedException(SuperGroupUsage usage) {
      super("The super group is used: " + usage);
      this.usage = usage;
    }

    public SuperGroupUsage usage() {
      return this.usage;
    }
  }

  class NameAlreadyExistsRuntimeException extends RuntimeException {}

  class TypeNotFoundRuntimeException extends RuntimeException {}
}
