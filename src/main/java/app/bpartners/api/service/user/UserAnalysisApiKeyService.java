package app.bpartners.api.service.user;

import static java.util.UUID.randomUUID;

import app.bpartners.api.model.User;
import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.implementation.UserAnalysisApiKeyRepositoryImpl;
import app.bpartners.api.service.user.analysis.*;
import java.util.List;
import lombok.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class UserAnalysisApiKeyService {
  private final UserAnalysisApiKeyRepositoryImpl userAnalysisApiKeyRepositoryImpl;
  private final AnalysisApiKeyApi analysisApiKeyApi;
  private final UserRepository userRepository;

  public UserAnalysisApiKeyService(
      UserAnalysisApiKeyRepositoryImpl userAnalysisApiKeyRepositoryImpl,
      AnalysisApiKeyApi analysisApiKeyApi,
      UserRepository userRepository) {
    this.userAnalysisApiKeyRepositoryImpl = userAnalysisApiKeyRepositoryImpl;
    this.analysisApiKeyApi = analysisApiKeyApi;
    this.userRepository = userRepository;
  }

  @SneakyThrows
  public UserAnalysisApiKey revokeAnalysisApiKey(UserAnalysisApiKey apiKeyToRevoke) {
    String apiKeyToRevokeValue = apiKeyToRevoke.getApiKey();
    RevokedAnalysisApiKey revokedAnalysisApiKey =
        analysisApiKeyApi.requestAnalysisApiKeyRevocation(
            apiKeyToRevoke.getUser().getAnalysisConsumerId(), apiKeyToRevokeValue);

    apiKeyToRevoke.setEnabled(false);
    apiKeyToRevoke.setExpirationDatetime(revokedAnalysisApiKey.revokedAt());

    return userAnalysisApiKeyRepositoryImpl.save(apiKeyToRevoke);
  }

  /** The user, saved with a new analysis consumer id when it has none. */
  public User withAnalysisConsumerId(User user) {
    if (user.getAnalysisConsumerId() != null) {
      return user;
    }
    return userRepository.save(
        user.toBuilder().analysisConsumerId(randomUUID().toString()).build());
  }

  @SneakyThrows
  public UserAnalysisApiKey getAnalysisApiKey(User user) {
    var consumerUser = withAnalysisConsumerId(user);
    List<CreatedAnalysisApiKey> createdAnalysisApiKeys =
        analysisApiKeyApi.createAnalysisApiKeys(consumerUser);

    var createdAnalysisApiKey = createdAnalysisApiKeys.getFirst();

    return new UserAnalysisApiKey()
        .toBuilder()
            .user(consumerUser)
            .apiKey(createdAnalysisApiKey.getKey())
            .creationDatetime(createdAnalysisApiKey.getCreationDatetime())
            .expirationDatetime(null)
            .enabled(true)
            .build();
  }
}
