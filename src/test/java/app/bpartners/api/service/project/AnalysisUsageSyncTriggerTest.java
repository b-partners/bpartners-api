package app.bpartners.api.service.project;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnalysisUsageSyncTriggerTest {
  EventProducer<AnalysisUsageSyncRequested> eventProducer = mock();
  AnalysisUsageSyncTrigger subject = new AnalysisUsageSyncTrigger(eventProducer);

  @Test
  void publishes_a_sync_request_for_the_user() {
    subject.request("user-1");

    verify(eventProducer).accept(List.of(new AnalysisUsageSyncRequested("user-1")));
  }

  @Test
  void ignores_an_unknown_user() {
    subject.request(null);

    verifyNoInteractions(eventProducer);
  }

  @Test
  void a_publishing_failure_does_not_fail_the_caller() {
    doThrow(new RuntimeException("down")).when(eventProducer).accept(any());

    assertDoesNotThrow(() -> subject.request("user-1"));
  }
}
