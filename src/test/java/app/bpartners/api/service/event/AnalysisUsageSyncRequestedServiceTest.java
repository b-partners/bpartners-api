package app.bpartners.api.service.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import app.bpartners.api.endpoint.event.model.AnalysisUsageSyncRequested;
import app.bpartners.api.service.project.AnalysisUsageSync;
import org.junit.jupiter.api.Test;

class AnalysisUsageSyncRequestedServiceTest {
  AnalysisUsageSync analysisUsageSync = mock();
  AnalysisUsageSyncRequestedService subject =
      new AnalysisUsageSyncRequestedService(analysisUsageSync);

  @Test
  void syncs_the_usage_of_the_user_of_the_event() {
    subject.accept(new AnalysisUsageSyncRequested("user-1"));

    verify(analysisUsageSync).sync("user-1");
  }
}
