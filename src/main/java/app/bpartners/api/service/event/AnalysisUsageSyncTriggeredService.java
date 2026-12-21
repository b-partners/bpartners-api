package app.bpartners.api.service.event;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncTriggered;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class AnalysisUsageSyncTriggeredService implements Consumer<AnalysisUsageSyncTriggered> {
  private final UserAnalysisApiKeyRepository userAnalysisApiKeyRepository;
  private final EventProducer eventProducer;

  @Override
  public void accept(AnalysisUsageSyncTriggered event) {
    var userIds = userAnalysisApiKeyRepository.findEnabledUserIds();
    log.info("[AUS] Analysis usage sync triggered, fanning out for {} user(s)", userIds.size());
    if (userIds.isEmpty()) {
      return;
    }
    eventProducer.accept(userIds.stream().map(AnalysisUsageSyncRequested::new).toList());
  }
}
