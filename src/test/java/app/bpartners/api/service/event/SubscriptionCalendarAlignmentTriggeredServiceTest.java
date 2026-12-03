package app.bpartners.api.service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentTriggered;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SubscriptionCalendarAlignmentTriggeredServiceTest {
  SubscriptionCalendarAlignmentService alignmentService = mock();
  EventProducer eventProducer = mock();
  SubscriptionCalendarAlignmentTriggeredService subject =
      new SubscriptionCalendarAlignmentTriggeredService(alignmentService, eventProducer);

  @Test
  void fans_out_one_alignment_request_per_committed_user_keeping_dry_run() {
    when(alignmentService.findUserIdsToAlign()).thenReturn(List.of("user_1", "user_2"));

    subject.accept(SubscriptionCalendarAlignmentTriggered.builder().dryRun(true).build());

    var captor = ArgumentCaptor.forClass(List.class);
    verify(eventProducer).accept(captor.capture());
    @SuppressWarnings("unchecked")
    var requests = (List<SubscriptionCalendarAlignmentRequested>) captor.getValue();
    assertEquals(
        List.of("user_1", "user_2"),
        requests.stream().map(SubscriptionCalendarAlignmentRequested::getUserId).toList());
    assertTrue(requests.stream().allMatch(SubscriptionCalendarAlignmentRequested::isDryRun));
  }

  @Test
  void produces_nothing_when_no_user_is_committed() {
    when(alignmentService.findUserIdsToAlign()).thenReturn(List.of());

    subject.accept(new SubscriptionCalendarAlignmentTriggered());

    verify(eventProducer, never()).accept(any());
  }
}
