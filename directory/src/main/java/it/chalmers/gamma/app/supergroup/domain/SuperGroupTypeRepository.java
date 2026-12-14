package it.chalmers.gamma.app.supergroup.domain;

import java.util.List;

public interface SuperGroupTypeRepository {

  void add(SuperGroupType superGroupType) throws SuperGroupTypeAlreadyExistsException;

  void delete(SuperGroupType superGroupType)
      throws SuperGroupTypeNotFoundException, SuperGroupTypeHasUsagesException;

  List<SuperGroupType> getAll();

  class SuperGroupTypeAlreadyExistsException extends Exception {
    public SuperGroupTypeAlreadyExistsException(String value) {
      super("Super group type: " + value + " already exists");
    }
  }

  class SuperGroupTypeNotFoundException extends Exception {}

  enum SuperGroupTypeUsage {
    SUPER_GROUPS,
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
