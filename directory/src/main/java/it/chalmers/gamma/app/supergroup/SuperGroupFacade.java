package it.chalmers.gamma.app.supergroup;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.supergroup.domain.*;
import it.chalmers.gamma.app.user.domain.Name;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class SuperGroupFacade {

  private final AccessGuard accessGuard;
  private final SuperGroupRepository superGroupRepository;
  private final SuperGroupTypeRepository superGroupTypeRepository;

  public SuperGroupFacade(
      AccessGuard accessGuard,
      SuperGroupRepository superGroupRepository,
      SuperGroupTypeRepository superGroupTypeRepository) {
    this.accessGuard = accessGuard;
    this.superGroupRepository = superGroupRepository;
    this.superGroupTypeRepository = superGroupTypeRepository;
  }

  public void addType(String type)
      throws SuperGroupTypeRepository.SuperGroupTypeAlreadyExistsException {
    accessGuard.require(isAdmin());

    this.superGroupTypeRepository.add(new SuperGroupType(type));
  }

  public void removeType(String type)
      throws SuperGroupTypeRepository.SuperGroupTypeNotFoundException,
          SuperGroupTypeRepository.SuperGroupTypeHasUsagesException {
    accessGuard.require(isAdmin());

    this.superGroupTypeRepository.delete(new SuperGroupType(type));
  }

  public List<String> getAllTypes() {
    accessGuard.requireEither(isAdmin(), isSignedIn());

    return this.superGroupTypeRepository.getAll().stream().map(SuperGroupType::value).toList();
  }

  public UUID createSuperGroup(NewSuperGroup newSuperGroup)
      throws SuperGroupRepository.SuperGroupAlreadyExistsException {
    accessGuard.require(isAdmin());

    SuperGroupId superGroupId = SuperGroupId.generate();

    this.superGroupRepository.save(
        new SuperGroup(
            superGroupId,
            0,
            new Name(newSuperGroup.name),
            new PrettyName(newSuperGroup.prettyName),
            new SuperGroupType(newSuperGroup.superGroupType),
            new Text(newSuperGroup.svDescription, newSuperGroup.enDescription),
            newSuperGroup.alumni().apply(Optional.empty())));

    return superGroupId.value();
  }

  public void updateSuperGroup(UpdateSuperGroup updateSuperGroup)
      throws SuperGroupRepository.SuperGroupNotFoundException {
    accessGuard.require(isAdmin());

    SuperGroup oldSuperGroup =
        this.superGroupRepository
            .get(new SuperGroupId(updateSuperGroup.id))
            .orElseThrow(SuperGroupRepository.SuperGroupNotFoundException::new);
    SuperGroup newSuperGroup =
        new SuperGroup(
            oldSuperGroup.id(),
            updateSuperGroup.version,
            new Name(updateSuperGroup.name),
            new PrettyName(updateSuperGroup.prettyName),
            new SuperGroupType(updateSuperGroup.type),
            new Text(updateSuperGroup.svDescription, updateSuperGroup.enDescription),
            updateSuperGroup
                .alumni()
                .apply(
                    oldSuperGroup
                        .alumniOf()
                        .filter(ignored -> SuperGroupType.isAlumni(updateSuperGroup.type()))));

    this.superGroupRepository.save(newSuperGroup);
  }

  public void deleteSuperGroup(UUID superGroupId)
      throws SuperGroupIsUsedException, SuperGroupNotFoundException {
    accessGuard.require(isAdmin());

    try {
      this.superGroupRepository.delete(new SuperGroupId(superGroupId));
    } catch (SuperGroupRepository.SuperGroupNotFoundException e) {
      throw new SuperGroupNotFoundException();
    } catch (SuperGroupRepository.SuperGroupIsUsedException e) {
      throw new SuperGroupIsUsedException(e.usage());
    }
  }

  public List<SuperGroupSummary> getAll() {
    accessGuard.requireEither(isAdmin(), isClientApi(), isSignedIn());

    return this.superGroupRepository.getAll().stream().map(SuperGroupSummary::new).toList();
  }

  public List<SuperGroupSummary> getAllSuperGroupsByType(String superGroupType) {
    accessGuard.require(isAdmin());

    return this.superGroupRepository.getAllByType(new SuperGroupType(superGroupType)).stream()
        .map(SuperGroupSummary::new)
        .toList();
  }

  public Optional<SuperGroupSummary> get(UUID superGroupId) {
    accessGuard.require(isSignedIn());

    return this.superGroupRepository
        .get(new SuperGroupId(superGroupId))
        .map(SuperGroupSummary::new);
  }

  public sealed interface AlumniEdit {
    record Keep() implements AlumniEdit {}

    record Clear() implements AlumniEdit {}

    record Link(SuperGroupId target) implements AlumniEdit {
      public Link {
        Objects.requireNonNull(target);
      }
    }

    default Optional<SuperGroupId> apply(Optional<SuperGroupId> previous) {
      return switch (this) {
        case Keep ignored -> previous;
        case Clear ignored -> Optional.empty();
        case Link(var target) -> Optional.of(target);
      };
    }
  }

  public record NewSuperGroup(
      String name,
      String prettyName,
      String superGroupType,
      String svDescription,
      String enDescription,
      AlumniEdit alumni) {}

  public record UpdateSuperGroup(
      UUID id,
      int version,
      String name,
      String prettyName,
      String type,
      String svDescription,
      String enDescription,
      AlumniEdit alumni) {}

  public static class SuperGroupNotFoundException extends Exception {}

  public static class SuperGroupIsUsedException extends Exception {
    private final SuperGroupRepository.SuperGroupUsage usage;

    public SuperGroupIsUsedException(SuperGroupRepository.SuperGroupUsage usage) {
      super("The super group is used: " + usage);
      this.usage = usage;
    }

    public SuperGroupRepository.SuperGroupUsage usage() {
      return this.usage;
    }
  }
}
