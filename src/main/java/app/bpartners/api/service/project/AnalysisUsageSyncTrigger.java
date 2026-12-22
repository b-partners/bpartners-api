package app.bpartners.api.service.project;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AnalysisUsageSyncTrigger {
  private final EventProducer<AnalysisUsageSyncRequested> eventProducer;

  public void request(String userId) {
    if (userId == null) {
      return;
    }
    try {
      eventProducer.accept(List.of(new AnalysisUsageSyncRequested(userId)));
    } catch (RuntimeException e) {
      log.warn("Unable to request the analysis usage sync of User(id={})", userId, e);
    }
  }
}
