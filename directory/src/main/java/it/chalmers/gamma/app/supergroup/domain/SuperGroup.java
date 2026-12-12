package it.chalmers.gamma.app.supergroup.domain;

import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.user.domain.Name;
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
