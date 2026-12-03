package app.bpartners.api.unit.event;

import static app.bpartners.api.endpoint.event.EventStack.EVENT_STACK_1;
import static app.bpartners.api.endpoint.event.EventStack.EVENT_STACK_2;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentTriggered;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SubscriptionCalendarAlignmentEventsTest {

  @Test
  void requested_event_exposes_its_payload_and_consumer_settings() {
    var event = SubscriptionCalendarAlignmentRequested.builder().userId("u1").dryRun(true).build();

    assertEquals("u1", event.getUserId());
    assertTrue(event.isDryRun());
    assertEquals(Duration.ofSeconds(300), event.maxConsumerDuration());
    assertEquals(Duration.ofSeconds(60), event.maxConsumerBackoffBetweenRetries());
    assertEquals(EVENT_STACK_1, event.getEventStack());
  }

  @Test
  void triggered_event_exposes_its_payload_and_consumer_settings() {
    var event = SubscriptionCalendarAlignmentTriggered.builder().dryRun(false).build();

    assertFalse(event.isDryRun());
    assertEquals(Duration.ofSeconds(300), event.maxConsumerDuration());
    assertEquals(Duration.ofSeconds(60), event.maxConsumerBackoffBetweenRetries());
    assertEquals(EVENT_STACK_2, event.getEventStack());
  }
}
