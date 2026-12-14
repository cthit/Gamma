package it.chalmers.gamma.app.datadeletion;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRecipientRepository;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequest;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestId;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DataDeletionFacade {

  private static final int MAX_RECIPIENT_LENGTH = 100;

  private final AccessGuard accessGuard;
  private final DataDeletionRequestRepository dataDeletionRequestRepository;
  private final DataDeletionRecipientRepository dataDeletionRecipientRepository;
  private final PublicProfiles profiles;

  public DataDeletionFacade(
      AccessGuard accessGuard,
      DataDeletionRequestRepository dataDeletionRequestRepository,
      DataDeletionRecipientRepository dataDeletionRecipientRepository,
      PublicProfiles profiles) {
    this.accessGuard = accessGuard;
    this.dataDeletionRequestRepository = dataDeletionRequestRepository;
    this.dataDeletionRecipientRepository = dataDeletionRecipientRepository;
    this.profiles = profiles;
  }

  public List<OpenRequestDTO> getOpenRequests() {
    this.accessGuard.require(isAdmin());

    Instant now = Instant.now();
    return this.dataDeletionRequestRepository.getAllOpen().stream()
        .sorted(Comparator.comparing(DataDeletionRequest::createdAt))
        .map(request -> new OpenRequestDTO(request, now))
        .toList();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<ClearedRequestDTO> getClearedRequests() {
    this.accessGuard.require(isAdmin());

    var requests = dataDeletionRequestRepository.getAllCleared();
    var administrators =
        requests.stream()
            .map(DataDeletionRequest::clearedBy)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    var people = profiles.publicProfiles(administrators);
    return requests.stream()
        .sorted(Comparator.comparing(DataDeletionRequest::clearedAt).reversed())
        .map(request ->
            new ClearedRequestDTO(
                request,
                Optional.ofNullable(request.clearedBy())
                    .map(people::get)
                    .map(PublicProfile::fullName)
                    .orElse(null)))
        .toList();
  }

  public void clear(UUID requestId)
      throws DataDeletionRequestRepository.RequestNotFoundException,
          DataDeletionRequestRepository.AlreadyClearedException {
    this.accessGuard.require(isAdmin());

    dataDeletionRequestRepository.clear(
        new DataDeletionRequestId(requestId), accessGuard.requireUser().userId());
  }

  public List<String> getRecipients() {
    this.accessGuard.require(isAdmin());

    return this.dataDeletionRecipientRepository.getAll().stream().map(Email::value).toList();
  }

  public void addRecipient(String email)
      throws DataDeletionRecipientRepository.RecipientAlreadyExistsException {
    this.accessGuard.require(isAdmin());

    String trimmed = email.trim();
    if (trimmed.length() > MAX_RECIPIENT_LENGTH) {
      throw new IllegalArgumentException("Email is too long");
    }

    this.dataDeletionRecipientRepository.add(new Email(trimmed));
  }

  public void removeRecipient(String email)
      throws DataDeletionRecipientRepository.RecipientNotFoundException {
    this.accessGuard.require(isAdmin());

    this.dataDeletionRecipientRepository.remove(new Email(email));
  }

  public Optional<ActionRequiredDTO> getActionRequired() {
    this.accessGuard.require(isAdmin());

    List<DataDeletionRequest> open = this.dataDeletionRequestRepository.getAllOpen();
    Instant now = Instant.now();
    long overdue = open.stream().filter(request -> request.isOverdue(now)).count();
    boolean noRecipients = this.dataDeletionRecipientRepository.getAll().isEmpty();

    if (overdue == 0 && !noRecipients) {
      return Optional.empty();
    }

    return Optional.of(new ActionRequiredDTO(open.size(), overdue, noRecipients));
  }

  public record OpenRequestDTO(
      UUID id,
      UUID userId,
      String cid,
      UUID clientUid,
      String clientName,
      String reason,
      LocalDate createdOn,
      LocalDate deadline,
      boolean overdue,
      long daysLeft,
      LocalDate reApprovedOn) {
    public OpenRequestDTO(DataDeletionRequest request, Instant now) {
      this(
          request.id().value(),
          request.userId().value(),
          request.cid().value(),
          request.clientUid().value(),
          request.clientName().value(),
          request.reason().name(),
          date(request.createdAt()),
          request.deadline(),
          request.isOverdue(now),
          ChronoUnit.DAYS.between(date(now), request.deadline()),
          date(request.reApprovedAt()));
    }
  }

  public record ClearedRequestDTO(
      UUID id,
      UUID userId,
      UUID clientUid,
      String reason,
      LocalDate createdOn,
      UUID clearedBy,
      String clearedByName,
      LocalDate clearedOn) {
    public ClearedRequestDTO(DataDeletionRequest request, String clearedByName) {
      this(
          request.id().value(),
          request.userId().value(),
          request.clientUid().value(),
          request.reason().name(),
          date(request.createdAt()),
          request.clearedBy() == null ? null : request.clearedBy().value(),
          clearedByName,
          date(request.clearedAt()));
    }
  }

  private static LocalDate date(Instant instant) {
    return instant == null ? null : instant.atZone(DataDeletionRequest.DEADLINE_ZONE).toLocalDate();
  }

  public record ActionRequiredDTO(int open, long overdue, boolean noRecipients) {}
}
