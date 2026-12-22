package app.bpartners.api.service.user;

import static app.bpartners.api.model.exception.ApiException.ExceptionType.SERVER_EXCEPTION;
import static java.time.Instant.now;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import app.bpartners.api.model.User;
import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.model.exception.ApiException;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.implementation.UserAnalysisApiKeyRepositoryImpl;
import app.bpartners.api.service.user.analysis.AnalysisApiKeyApi;
import app.bpartners.api.service.user.analysis.CreatedAnalysisApiKey;
import app.bpartners.api.service.user.analysis.RevokedAnalysisApiKey;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class UserAnalysisApiKeyServiceTest {
  UserAnalysisApiKeyRepositoryImpl userAnalysisApiKeyRepositoryMock = mock();
  AnalysisApiKeyApi analysisApiKeyApi = mock();
  UserRepository userRepository = mock();
  UserAnalysisApiKeyService subject =
      new UserAnalysisApiKeyService(
          userAnalysisApiKeyRepositoryMock, analysisApiKeyApi, userRepository);

  @Test
  void successfully_revoke_analysis_api_key() {
    var user = User.builder().analysisConsumerId(randomUUID().toString()).build();
    String apiKeyStr = "apikey-to-revoke";
    UserAnalysisApiKey apiKey =
        UserAnalysisApiKey.builder().user(user).apiKey(apiKeyStr).enabled(true).build();
    RevokedAnalysisApiKey revokedAnalysisApiKey = new RevokedAnalysisApiKey(apiKeyStr, now());
    when(analysisApiKeyApi.requestAnalysisApiKeyRevocation(user.getAnalysisConsumerId(), apiKeyStr))
        .thenReturn(revokedAnalysisApiKey);
    when(userAnalysisApiKeyRepositoryMock.save(any())).thenAnswer(i -> i.getArgument(0));

    UserAnalysisApiKey actual = subject.revokeAnalysisApiKey(apiKey);

    assertFalse(actual.isEnabled());
    assertNotNull(actual.getExpirationDatetime());
    assertEquals(apiKeyStr, actual.getApiKey());
    verify(userAnalysisApiKeyRepositoryMock).save(apiKey);
  }

  @Test
  void throw_exception_when_revocation_api_fails() {
    var user = User.builder().analysisConsumerId(randomUUID().toString()).build();
    String apiKeyStr = "apikey-to-revoke";
    UserAnalysisApiKey apiKey = UserAnalysisApiKey.builder().user(user).apiKey(apiKeyStr).build();
    when(analysisApiKeyApi.requestAnalysisApiKeyRevocation(user.getAnalysisConsumerId(), apiKeyStr))
        .thenThrow(
            new RuntimeException(
                "API exception occurred while attempting to revoke analysis api key "
                    + hide(apiKeyStr)));

    var actualException =
        assertThrows(RuntimeException.class, () -> subject.revokeAnalysisApiKey(apiKey));

    assertEquals(
        "API exception occurred while attempting to revoke analysis api key " + hide(apiKeyStr),
        actualException.getMessage());
    verify(userAnalysisApiKeyRepositoryMock, never()).save(any());
  }

  @Test
  void successfully_get_analysis_api_key() {
    var createdApiKey = new CreatedAnalysisApiKey("apikey", now());
    when(analysisApiKeyApi.createAnalysisApiKeys(any())).thenReturn(List.of(createdApiKey));

    var user = User.builder().analysisConsumerId(randomUUID().toString()).build();
    UserAnalysisApiKey actual = subject.getAnalysisApiKey(user);

    assertEquals(createdApiKey.getKey(), actual.getApiKey());
    assertEquals(user, actual.getUser());
    verifyNoInteractions(userRepository);
  }

  @Test
  void a_user_without_consumer_id_gets_the_consumer_having_its_email() {
    var consumerId = randomUUID().toString();
    var user = User.builder().id(randomUUID().toString()).email("john@doe.com").build();
    when(analysisApiKeyApi.findConsumerIdByEmail("john@doe.com"))
        .thenReturn(Optional.of(consumerId));
    when(userRepository.save(any())).thenAnswer(i -> i.getArgument(0));

    var actual = subject.withAnalysisConsumerId(user);

    assertEquals(consumerId, actual.getAnalysisConsumerId());
    verify(analysisApiKeyApi, never()).createConsumer(any());
    verify(userRepository).save(actual);
  }

  @Test
  void a_user_without_consumer_id_and_without_consumer_gets_a_created_one() {
    var consumerId = randomUUID().toString();
    var user = User.builder().id(randomUUID().toString()).email("john@doe.com").build();
    when(analysisApiKeyApi.findConsumerIdByEmail("john@doe.com")).thenReturn(Optional.empty());
    when(analysisApiKeyApi.createConsumer(user)).thenReturn(consumerId);
    when(userRepository.save(any())).thenAnswer(i -> i.getArgument(0));

    var actual = subject.withAnalysisConsumerId(user);

    assertEquals(consumerId, actual.getAnalysisConsumerId());
    verify(userRepository).save(actual);
  }

  @Test
  void a_consumer_created_meanwhile_by_another_call_is_taken_after_the_conflict() {
    var consumerId = randomUUID().toString();
    var user = User.builder().id(randomUUID().toString()).email("john@doe.com").build();
    when(analysisApiKeyApi.findConsumerIdByEmail("john@doe.com"))
        .thenReturn(Optional.empty(), Optional.of(consumerId));
    when(analysisApiKeyApi.createConsumer(user))
        .thenThrow(new ApiException(SERVER_EXCEPTION, "conflict", HttpStatus.CONFLICT));
    when(userRepository.save(any())).thenAnswer(i -> i.getArgument(0));

    assertEquals(consumerId, subject.withAnalysisConsumerId(user).getAnalysisConsumerId());
  }

  @Test
  void another_failure_to_create_the_consumer_is_not_hidden() {
    var user = User.builder().id(randomUUID().toString()).email("john@doe.com").build();
    when(analysisApiKeyApi.findConsumerIdByEmail("john@doe.com")).thenReturn(Optional.empty());
    when(analysisApiKeyApi.createConsumer(user))
        .thenThrow(new ApiException(SERVER_EXCEPTION, "down", HttpStatus.BAD_GATEWAY));

    assertThrows(ApiException.class, () -> subject.withAnalysisConsumerId(user));
    verify(userRepository, never()).save(any());
  }

  @Test
  void throw_exception_when_api_exception_occurs() {
    var userEmail = randomUUID() + "@email.com";
    var user = User.builder().analysisConsumerId(randomUUID().toString()).email(userEmail).build();
    when(analysisApiKeyApi.createAnalysisApiKeys(any()))
        .thenThrow(
            new RuntimeException(
                "API exception occurred while attempting to create user.email="
                    + userEmail
                    + " analysis api key"));

    var actualException =
        assertThrows(RuntimeException.class, () -> subject.getAnalysisApiKey(user));

    assertEquals(
        "API exception occurred while attempting to create user.email="
            + userEmail
            + " analysis api key",
        actualException.getMessage());
  }

  @Test
  void throw_exception_when_api_returns_empty_list() {
    var userEmail = randomUUID() + "@email.com";
    var user = User.builder().analysisConsumerId(randomUUID().toString()).email(userEmail).build();
    when(analysisApiKeyApi.createAnalysisApiKeys(any())).thenReturn(List.of());

    assertThrows(RuntimeException.class, () -> subject.getAnalysisApiKey(user));
  }

  static String hide(String apiKey) {
    int keyLength = apiKey.length();
    int hideRange = keyLength / (keyLength / 6);
    String shownPart = apiKey.substring(hideRange, (keyLength - hideRange));
    String hider = "*".repeat(hideRange);

    return hider + shownPart + hider;
  }
}
