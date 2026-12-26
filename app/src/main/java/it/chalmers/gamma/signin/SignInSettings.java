package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SignInSettings {
  @FunctionalInterface
  public interface Queries {
    Details get(UserId user);
  }

  public record Details(
      boolean hasPassword,
      List<Passkey> passkeys,
      boolean totpEnabled,
      boolean emailRecovery,
      boolean recoveryEmailUnverified,
      Instant recoveryKeyCreatedAt,
      boolean isAdmin) {
    public Details {
      passkeys = List.copyOf(passkeys);
    }

    public boolean hasRecoveryKey() {
      return recoveryKeyCreatedAt != null;
    }
  }

  private final AccessGuard access;
  private final Queries queries;

  public SignInSettings(AccessGuard access, Queries queries) {
    this.access = access;
    this.queries = queries;
  }

  public Details mine() {
    return queries.get(access.requireUser().userId());
  }

  public Details forUser(UserId id) {
    return queries.get(id);
  }
}
