package it.chalmers.gamma.app.supergroup.domain;

import java.util.List;

public interface SuperGroupTypeRepository {

  void add(SuperGroupType superGroupType) throws SuperGroupTypeAlreadyExistsException;

  /** Deletes a super group type, unless super groups have it or API keys use it. */
  void delete(SuperGroupType superGroupType)
      throws SuperGroupTypeNotFoundException, SuperGroupTypeHasUsagesException;

  List<SuperGroupType> getAll();

  class SuperGroupTypeAlreadyExistsException extends Exception {
    public SuperGroupTypeAlreadyExistsException(String value) {
      super("Super group type: " + value + " already exists");
    }
  }

  class SuperGroupTypeNotFoundException extends Exception {}

  /** What keeps a super group type from being deleted. */
  enum SuperGroupTypeUsage {
    /** Super groups have the type. */
    SUPER_GROUPS,
    /** The settings of API keys use the type. */
    API_KEYS
  }

  class SuperGroupTypeHasUsagesException extends Exception {
    private final SuperGroupTypeUsage usage;

    public SuperGroupTypeHasUsagesException(SuperGroupTypeUsage usage) {
      super("The super group type is used: " + usage);
      this.usage = usage;
    }

    public SuperGroupTypeUsage usage() {
      return this.usage;
    }
  }
}
