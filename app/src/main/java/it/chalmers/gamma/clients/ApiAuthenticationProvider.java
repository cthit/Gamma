package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;

public class ApiAuthenticationProvider implements AuthenticationProvider {

  private final ApiKeyRepository apiKeyRepository;
  private final Clients clients;
  private final PasswordEncoder passwordEncoder;

  public ApiAuthenticationProvider(
      ApiKeyRepository apiKeyRepository, Clients clients, PasswordEncoder passwordEncoder) {
    this.apiKeyRepository = apiKeyRepository;
    this.clients = clients;
    this.passwordEncoder = passwordEncoder;
  }

  @Override
  public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    ApiAuthenticationToken apiAuthenticationToken = (ApiAuthenticationToken) authentication;
    final ApiKey apiKey =
        this.apiKeyRepository
            .getById(new ApiKeyId(apiAuthenticationToken.getCredentials().apiKeyId()))
            .orElseThrow(ApiAuthenticationException::new);

    if (!passwordEncoder.matches(
        apiAuthenticationToken.getCredentials().token(), apiKey.apiKeyToken().value())) {
      throw new ApiAuthenticationException();
    }

    final Optional<ClientUid> maybeClient = clientFor(apiKey);

    return ApiAuthenticationToken.fromAuthenticatedApiKey(
        new Caller.Service(apiKey.id(), apiKey.keyType(), maybeClient));
  }

  private Optional<ClientUid> clientFor(ApiKey key) {
    if (key.keyType() != ApiKeyType.CLIENT) return Optional.empty();
    return Optional.of(
        this.clients.withApiKey(key.id()).orElseThrow(ApiAuthenticationException::new));
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return ApiAuthenticationToken.class.isAssignableFrom(authentication);
  }

  public static class ApiAuthenticationException extends AuthenticationException {
    public ApiAuthenticationException() {
      super("Exception when trying to authenticate api key");
    }
  }
}
