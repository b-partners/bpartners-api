package app.bpartners.api.service.event;

import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SubscriptionCalendarAlignmentRequestedService
    implements Consumer<SubscriptionCalendarAlignmentRequested> {
  private final SubscriptionCalendarAlignmentService subscriptionCalendarAlignmentService;

  @Override
  public void accept(SubscriptionCalendarAlignmentRequested event) {
    subscriptionCalendarAlignmentService.align(event.getUserId(), event.isDryRun());
  }
}
