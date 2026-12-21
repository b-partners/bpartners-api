package app.bpartners.api.service.event;

import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import app.bpartners.api.service.project.AnalysisUsageSync;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class AnalysisUsageSyncRequestedService implements Consumer<AnalysisUsageSyncRequested> {
  private final AnalysisUsageSync analysisUsageSync;

  @Override
  public void accept(AnalysisUsageSyncRequested event) {
    log.info("[AUS] Syncing the analysis usage of User(id={})", event.getUserId());
    analysisUsageSync.sync(event.getUserId());
  }
}
