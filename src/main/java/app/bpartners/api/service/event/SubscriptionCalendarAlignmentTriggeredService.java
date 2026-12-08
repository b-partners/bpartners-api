package app.bpartners.api.service.event;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentTriggered;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class SubscriptionCalendarAlignmentTriggeredService
    implements Consumer<SubscriptionCalendarAlignmentTriggered> {
  private final SubscriptionCalendarAlignmentService subscriptionCalendarAlignmentService;
  private final EventProducer eventProducer;

  @Override
  public void accept(SubscriptionCalendarAlignmentTriggered event) {
    var userIds = subscriptionCalendarAlignmentService.findUserIdsToAlign();
    log.info(
        "Subscription calendar alignment triggered (dryRun={}), fanning out for {} committed"
            + " user(s)",
        event.isDryRun(),
        userIds.size());
    if (userIds.isEmpty()) {
      return;
    }
    eventProducer.accept(
        userIds.stream()
            .map(
                userId ->
                    SubscriptionCalendarAlignmentRequested.builder()
                        .userId(userId)
                        .dryRun(event.isDryRun())
                        .build())
            .toList());
  }
}
