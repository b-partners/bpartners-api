package app.bpartners.api.service.event;

import static java.util.UUID.randomUUID;

import app.bpartners.api.endpoint.event.model.UserAnalysisApiKeyCreation;
import app.bpartners.api.endpoint.event.model.UserAnalysisApiKeyDeactivation;
import app.bpartners.api.endpoint.event.model.UserApiKeyRepairRequested;
import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.user.UserAnalysisApiKeyService;
import app.bpartners.api.service.user.analysis.AnalysisApiKeyApi;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class UserApiKeyRepairRequestedService implements Consumer<UserApiKeyRepairRequested> {
  private static final String PREFIX = "[UAKR] ";
  private final UserRepository userRepository;
  private final AnalysisApiKeyApi analysisApiKeyApi;
  private final UserAnalysisApiKeyService userAnalysisApiKeyService;
  private final UserAnalysisApiKeyCreationService userAnalysisApiKeyCreationService;
  private final UserAnalysisApiKeyDeactivationService userAnalysisApiKeyDeactivationService;

  @Override
  public void accept(UserApiKeyRepairRequested event) {
    var userId = event.getUserId();
    var user = userRepository.getById(userId);
    if (user.getApiKey() == null) {
      userRepository.save(user.toBuilder().apiKey(randomUUID().toString()).build());
      log.info(PREFIX + "User(id={}) had no dashboard api key, one was generated", userId);
    }
    var enabledKeys =
        user.getAnalysisApiKeys().stream().filter(UserAnalysisApiKey::isEnabled).toList();
    var unrecognizedKeys =
        enabledKeys.stream()
            .filter(key -> !analysisApiKeyApi.isRecognized(key.getApiKey()))
            .toList();
    if (unrecognizedKeys.size() == enabledKeys.size()) {
      if (userAnalysisApiKeyService
          .alignWithExistingConsumer(userRepository.getById(userId))
          .isEmpty()) {
        log.warn(PREFIX + "User(id={}) has no consumer in the analysis api, not repaired", userId);
        return;
      }
      userAnalysisApiKeyCreationService.accept(new UserAnalysisApiKeyCreation(userId));
    }
    unrecognizedKeys.forEach(
        key ->
            userAnalysisApiKeyDeactivationService.accept(
                new UserAnalysisApiKeyDeactivation(userId, key.getId())));
  }
}
