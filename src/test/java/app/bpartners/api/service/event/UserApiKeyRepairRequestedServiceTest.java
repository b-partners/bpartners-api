package app.bpartners.api.service.event;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import app.bpartners.api.endpoint.event.model.UserAnalysisApiKeyCreation;
import app.bpartners.api.endpoint.event.model.UserAnalysisApiKeyDeactivation;
import app.bpartners.api.endpoint.event.model.UserApiKeyRepairRequested;
import app.bpartners.api.model.User;
import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.user.UserAnalysisApiKeyService;
import app.bpartners.api.service.user.analysis.AnalysisApiKeyApi;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class UserApiKeyRepairRequestedServiceTest {
  UserRepository userRepositoryMock = mock();
  AnalysisApiKeyApi analysisApiKeyApiMock = mock();
  UserAnalysisApiKeyService analysisKeyServiceMock = mock();
  UserAnalysisApiKeyCreationService analysisCreationMock = mock();
  UserAnalysisApiKeyDeactivationService analysisDeactivationMock = mock();
  UserApiKeyRepairRequestedService subject =
      new UserApiKeyRepairRequestedService(
          userRepositoryMock,
          analysisApiKeyApiMock,
          analysisKeyServiceMock,
          analysisCreationMock,
          analysisDeactivationMock);

  String userId = randomUUID().toString();

  private static UserAnalysisApiKey enabledKey() {
    return UserAnalysisApiKey.builder()
        .id(randomUUID().toString())
        .apiKey(randomUUID().toString())
        .enabled(true)
        .build();
  }

  private User userWith(UserAnalysisApiKey... keys) {
    var user =
        User.builder()
            .id(userId)
            .apiKey(randomUUID().toString())
            .analysisApiKeys(List.of(keys))
            .build();
    when(userRepositoryMock.getById(userId)).thenReturn(user);
    when(analysisKeyServiceMock.alignWithExistingConsumer(user)).thenReturn(Optional.of(user));
    return user;
  }

  @Test
  void keeps_a_recognized_key_and_deactivates_only_the_unrecognized_ones() {
    var recognized = enabledKey();
    var unrecognized = enabledKey();
    userWith(recognized, unrecognized);
    when(analysisApiKeyApiMock.isRecognized(recognized.getApiKey())).thenReturn(true);
    when(analysisApiKeyApiMock.isRecognized(unrecognized.getApiKey())).thenReturn(false);

    subject.accept(new UserApiKeyRepairRequested(userId));

    verify(analysisCreationMock, never()).accept(new UserAnalysisApiKeyCreation(userId));
    verify(analysisDeactivationMock)
        .accept(new UserAnalysisApiKeyDeactivation(userId, unrecognized.getId()));
    verify(analysisDeactivationMock, never())
        .accept(new UserAnalysisApiKeyDeactivation(userId, recognized.getId()));
  }

  @Test
  void creates_an_analysis_key_before_deactivating_when_no_enabled_key_is_recognized() {
    var unrecognized = enabledKey();
    userWith(unrecognized);
    when(analysisApiKeyApiMock.isRecognized(unrecognized.getApiKey())).thenReturn(false);

    subject.accept(new UserApiKeyRepairRequested(userId));

    var order = inOrder(analysisCreationMock, analysisDeactivationMock);
    order.verify(analysisCreationMock).accept(new UserAnalysisApiKeyCreation(userId));
    order
        .verify(analysisDeactivationMock)
        .accept(new UserAnalysisApiKeyDeactivation(userId, unrecognized.getId()));
  }

  @Test
  void creates_an_analysis_key_when_the_user_has_no_enabled_key() {
    var disabled = enabledKey();
    disabled.setEnabled(false);
    userWith(disabled);

    subject.accept(new UserApiKeyRepairRequested(userId));

    verify(analysisCreationMock).accept(new UserAnalysisApiKeyCreation(userId));
    verifyNoInteractions(analysisApiKeyApiMock, analysisDeactivationMock);
  }

  @Test
  void does_not_repair_a_user_without_existing_consumer() {
    var unrecognized = enabledKey();
    var user = userWith(unrecognized);
    when(analysisKeyServiceMock.alignWithExistingConsumer(user)).thenReturn(Optional.empty());
    when(analysisApiKeyApiMock.isRecognized(unrecognized.getApiKey())).thenReturn(false);

    subject.accept(new UserApiKeyRepairRequested(userId));

    verifyNoInteractions(analysisCreationMock, analysisDeactivationMock);
  }

  @Test
  void generates_a_dashboard_api_key_when_the_user_has_none() {
    var user = User.builder().id(userId).analysisApiKeys(List.of()).build();
    when(userRepositoryMock.getById(userId)).thenReturn(user);

    subject.accept(new UserApiKeyRepairRequested(userId));

    var saved = ArgumentCaptor.forClass(User.class);
    verify(userRepositoryMock).save(saved.capture());
    assertNotNull(saved.getValue().getApiKey());
  }

  @Test
  void keeps_the_dashboard_api_key_the_user_already_has() {
    var recognized = enabledKey();
    userWith(recognized);
    when(analysisApiKeyApiMock.isRecognized(recognized.getApiKey())).thenReturn(true);

    subject.accept(new UserApiKeyRepairRequested(userId));

    verify(userRepositoryMock, never()).save(org.mockito.ArgumentMatchers.<User>any());
  }
}
