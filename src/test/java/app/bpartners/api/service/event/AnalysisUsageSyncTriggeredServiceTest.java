package app.bpartners.api.service.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncTriggered;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnalysisUsageSyncTriggeredServiceTest {
  UserAnalysisApiKeyRepository userAnalysisApiKeyRepository = mock();
  EventProducer eventProducer = mock();
  AnalysisUsageSyncTriggeredService subject =
      new AnalysisUsageSyncTriggeredService(userAnalysisApiKeyRepository, eventProducer);

  @Test
  void requests_a_sync_for_each_user_with_an_enabled_key() {
    when(userAnalysisApiKeyRepository.findEnabledUserIds()).thenReturn(List.of("u1", "u2"));

    subject.accept(new AnalysisUsageSyncTriggered());

    verify(eventProducer)
        .accept(
            List.of(new AnalysisUsageSyncRequested("u1"), new AnalysisUsageSyncRequested("u2")));
  }

  @Test
  void sends_nothing_without_user() {
    when(userAnalysisApiKeyRepository.findEnabledUserIds()).thenReturn(List.of());

    subject.accept(new AnalysisUsageSyncTriggered());

    verifyNoInteractions(eventProducer);
  }
}
