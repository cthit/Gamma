package it.chalmers.gamma.groups;

import it.chalmers.gamma.people.Name;
import it.chalmers.gamma.platform.PrettyName;
import it.chalmers.gamma.platform.Text;
import java.util.Objects;
import java.util.Optional;

public record SuperGroup(
    SuperGroupId id,
    int version,
    Name name,
    PrettyName prettyName,
    SuperGroupType type,
    Text description,
    Optional<SuperGroupId> alumniOf) {

  public SuperGroup(
      SuperGroupId id,
      int version,
      Name name,
      PrettyName prettyName,
      SuperGroupType type,
      Text description) {
    this(id, version, name, prettyName, type, description, Optional.empty());
  }

  public SuperGroup {
    Objects.requireNonNull(id);
    Objects.requireNonNull(name);
    Objects.requireNonNull(prettyName);
    Objects.requireNonNull(type);
    Objects.requireNonNull(description);
    Objects.requireNonNull(alumniOf);
    if (alumniOf.isPresent()
        && (!SuperGroupType.isAlumni(type.value()) || alumniOf.get().equals(id))) {
      throw new InvalidAlumniLinkException();
    }
  }

  public static class InvalidAlumniLinkException extends IllegalArgumentException {}
}
