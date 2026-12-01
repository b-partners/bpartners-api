package app.bpartners.api.service.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import org.junit.jupiter.api.Test;

class SubscriptionCalendarAlignmentRequestedServiceTest {
  SubscriptionCalendarAlignmentService alignmentService = mock();
  SubscriptionCalendarAlignmentRequestedService subject =
      new SubscriptionCalendarAlignmentRequestedService(alignmentService);

  @Test
  void aligns_the_requested_user() {
    subject.accept(
        SubscriptionCalendarAlignmentRequested.builder().userId("user_1").dryRun(false).build());

    verify(alignmentService).align("user_1", false);
  }
}
