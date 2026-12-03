package app.bpartners.api.unit.service;

import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.CANCELLED_AT_PERIOD_END;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SCHEDULED;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SHIFTED_TO_CALENDAR_MONTH;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_CANCELLATION_PENDING;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_MANAGED_BY_SCHEDULE;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_NOT_ACTIVE;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_NOT_BILLED_ON_CALENDAR_MONTHS;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_YEARLY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import app.bpartners.api.model.User;
import app.bpartners.api.model.UserSubscriptionCommitment;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.UserSubscriptionCommitmentJpaRepository;
import app.bpartners.api.service.subscription.StripeSubscriptionService;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import com.stripe.StripeClient;
import com.stripe.model.Price;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import com.stripe.model.SubscriptionItemCollection;
import com.stripe.model.SubscriptionSchedule;
import com.stripe.param.SubscriptionScheduleCreateParams;
import com.stripe.param.SubscriptionScheduleUpdateParams;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.service.SubscriptionScheduleService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SubscriptionCalendarAlignmentServiceTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final String USER_ID = "user_id";
  private static final String CUSTOMER_ID = "cus_1";
  private static final String COMMITMENT_ID = "commitment_id";
  private static final LocalDate PERIOD_END = LocalDate.of(2030, 1, 1);

  StripeClient stripeClient = mock();
  SubscriptionScheduleService scheduleService = mock();
  com.stripe.service.SubscriptionService subscriptionService = mock();
  UserRepository userRepository = mock();
  UserSubscriptionCommitmentJpaRepository commitmentRepository = mock();
  StripeSubscriptionService stripeSubscriptionService = mock();
  SubscriptionCalendarAlignmentService subject =
      new SubscriptionCalendarAlignmentService(
          stripeClient, userRepository, commitmentRepository, stripeSubscriptionService);

  @BeforeEach
  void setUp() throws Exception {
    when(stripeClient.subscriptionSchedules()).thenReturn(scheduleService);
    when(stripeClient.subscriptions()).thenReturn(subscriptionService);
    var user = mock(User.class);
    when(user.getUserSubscriptionId()).thenReturn(CUSTOMER_ID);
    when(userRepository.getById(USER_ID)).thenReturn(user);
    var schedule = new SubscriptionSchedule();
    schedule.setId("sub_sched_1");
    var currentPhase = new SubscriptionSchedule.Phase();
    currentPhase.setStartDate(epochSecondOf(PERIOD_END.minusDays(20)));
    schedule.setPhases(List.of(currentPhase));
    when(scheduleService.create(any(SubscriptionScheduleCreateParams.class))).thenReturn(schedule);
  }

  @Test
  void schedules_calendar_month_start_and_stop_at_last_full_month_before_commitment_end()
      throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    givenSubscriptions(monthlySubscription("sub_1", true));

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_1", SCHEDULED), outcomes);
    var createCaptor = ArgumentCaptor.forClass(SubscriptionScheduleCreateParams.class);
    verify(scheduleService).create(createCaptor.capture());
    assertEquals("sub_1", createCaptor.getValue().getFromSubscription());
    var updateCaptor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(eq("sub_sched_1"), updateCaptor.capture());
    var params = updateCaptor.getValue();
    assertEquals(SubscriptionScheduleUpdateParams.EndBehavior.CANCEL, params.getEndBehavior());
    var phases = params.getPhases();
    assertEquals(6, phases.size());
    assertEquals(epochSecondOf(PERIOD_END.minusDays(20)), phases.get(0).getStartDate());
    assertEquals(epochSecondOf(PERIOD_END), phases.get(0).getEndDate());
    for (var index = 1; index < phases.size(); index++) {
      var phase = phases.get(index);
      assertNull(phase.getStartDate());
      assertEquals(
          epochSecondOf(PERIOD_END.plusMonths(index)),
          phase.getEndDate(),
          "phase " + index + " must end on a calendar month start");
      assertEquals(
          SubscriptionScheduleUpdateParams.Phase.BillingCycleAnchor.PHASE_START,
          phase.getBillingCycleAnchor());
      assertEquals("price_1", phase.getItems().getFirst().getPrice());
    }
    assertEquals(epochSecondOf(LocalDate.of(2030, 6, 1)), phases.getLast().getEndDate());
    assertEquals(
        COMMITMENT_ID, ((Map<?, ?>) params.getMetadata()).get("user_subscription_commitment_id"));
  }

  @Test
  void keeps_stop_on_commitment_end_when_it_falls_on_a_month_start() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 1));
    givenSubscriptions(monthlySubscription("sub_1", true));

    subject.align(USER_ID, false);

    var updateCaptor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(anyString(), updateCaptor.capture());
    assertEquals(
        epochSecondOf(LocalDate.of(2030, 6, 1)),
        updateCaptor.getValue().getPhases().getLast().getEndDate());
  }

  @Test
  void bills_on_the_first_of_every_month_in_paris_across_daylight_saving_changes()
      throws Exception {
    var firstOfDecember = LocalDate.of(2026, 12, 1);
    givenCommitmentEndingOn(LocalDate.of(2027, 11, 15));
    var billedOnTheFirst = monthlySubscription("sub_1", true);
    billedOnTheFirst.setCurrentPeriodEnd(epochSecondOf(firstOfDecember));
    givenSubscriptions(billedOnTheFirst);

    subject.align(USER_ID, false);

    var captor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(anyString(), captor.capture());
    var phases = captor.getValue().getPhases();
    assertEquals(12, phases.size());
    for (var index = 1; index < phases.size(); index++) {
      assertEquals(
          firstOfDecember.plusMonths(index).atStartOfDay(PARIS).toEpochSecond(),
          phases.get(index).getEndDate());
      assertEquals(
          1,
          Instant.ofEpochSecond((Long) phases.get(index).getEndDate())
              .atZone(PARIS)
              .toLocalDate()
              .getDayOfMonth());
    }
    assertEquals(epochSecondOf(LocalDate.of(2027, 11, 1)), phases.getLast().getEndDate());
  }

  @Test
  void rebuilds_inline_price_when_checkout_price_is_inactive() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    givenSubscriptions(monthlySubscription("sub_1", false));

    subject.align(USER_ID, false);

    var updateCaptor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(anyString(), updateCaptor.capture());
    var item = updateCaptor.getValue().getPhases().get(1).getItems().getFirst();
    assertNull(item.getPrice());
    assertEquals("prod_1", item.getPriceData().getProduct());
    assertEquals(2_400L, item.getPriceData().getUnitAmount());
    assertEquals("eur", item.getPriceData().getCurrency());
  }

  @Test
  void dry_run_writes_nothing_on_stripe() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    givenSubscriptions(monthlySubscription("sub_1", true));

    var outcomes = subject.align(USER_ID, true);

    assertEquals(Map.of("sub_1", SCHEDULED), outcomes);
    verifyNoInteractions(scheduleService, subscriptionService);
  }

  @Test
  void cancels_at_period_end_when_commitment_stops_before_next_calendar_month() throws Exception {
    givenCommitmentEndingOn(PERIOD_END.plusDays(10));
    givenSubscriptions(monthlySubscription("sub_1", true));

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_1", CANCELLED_AT_PERIOD_END), outcomes);
    var captor = ArgumentCaptor.forClass(SubscriptionUpdateParams.class);
    verify(subscriptionService).update(eq("sub_1"), captor.capture());
    assertTrue(captor.getValue().getCancelAtPeriodEnd());
    verify(scheduleService, never()).create(any(SubscriptionScheduleCreateParams.class));
  }

  @Test
  void skips_subscriptions_that_must_not_be_aligned() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var notActive = monthlySubscription("sub_not_active", true);
    notActive.setStatus("past_due");
    var yearly = monthlySubscription("sub_yearly", true);
    yearly.getItems().getData().getFirst().getPrice().getRecurring().setInterval("year");
    var cancelling = monthlySubscription("sub_cancelling", true);
    cancelling.setCancelAtPeriodEnd(true);
    var scheduled = monthlySubscription("sub_scheduled", true);
    scheduled.setSchedule("sub_sched_existing");
    var noPeriodEnd = monthlySubscription("sub_no_period_end", true);
    noPeriodEnd.setCurrentPeriodEnd(null);
    givenSubscriptions(notActive, yearly, cancelling, scheduled, noPeriodEnd);

    var outcomes = subject.align(USER_ID, false);

    assertEquals(
        Map.of(
            "sub_not_active", SKIPPED_NOT_ACTIVE,
            "sub_yearly", SKIPPED_YEARLY,
            "sub_cancelling", SKIPPED_CANCELLATION_PENDING,
            "sub_scheduled", SKIPPED_MANAGED_BY_SCHEDULE,
            "sub_no_period_end", SKIPPED_NOT_BILLED_ON_CALENDAR_MONTHS),
        outcomes);
    verifyNoInteractions(scheduleService, subscriptionService);
  }

  @Test
  void does_nothing_without_active_commitment() throws Exception {
    var expired =
        UserSubscriptionCommitment.builder()
            .id(COMMITMENT_ID)
            .commitmentEndDatetime(LocalDate.of(2030, 6, 15).atStartOfDay(PARIS).toInstant())
            .expiredDatetime(Instant.now())
            .build();
    when(commitmentRepository.findAllByUserId(USER_ID)).thenReturn(List.of(expired));

    assertTrue(subject.align(USER_ID, false).isEmpty());
    verify(stripeSubscriptionService, never()).getStripeSubscriptionsFromStripeCustomerId(any());
  }

  @Test
  void keeps_period_end_as_first_phase_end_when_billed_on_the_first_at_any_hour() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var billedInTheAfternoon = monthlySubscription("sub_1", true);
    var periodEnd = PERIOD_END.atTime(14, 32).atZone(PARIS).toEpochSecond();
    billedInTheAfternoon.setCurrentPeriodEnd(periodEnd);
    givenSubscriptions(billedInTheAfternoon);

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_1", SCHEDULED), outcomes);
    var captor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(eq("sub_sched_1"), captor.capture());
    assertEquals(periodEnd, captor.getValue().getPhases().get(0).getEndDate());
    assertNull(captor.getValue().getPhases().get(0).getTrialEnd());
    verify(subscriptionService, never()).update(anyString(), any(SubscriptionUpdateParams.class));
  }

  @Test
  void shifts_next_invoice_to_next_calendar_month_start_then_schedules_stop() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var endOfMonth = monthlySubscription("sub_1", true);
    endOfMonth.setCurrentPeriodEnd(epochSecondOf(LocalDate.of(2029, 12, 31)));
    givenSubscriptions(endOfMonth);

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_1", SHIFTED_TO_CALENDAR_MONTH), outcomes);
    var shiftCaptor = ArgumentCaptor.forClass(SubscriptionUpdateParams.class);
    verify(subscriptionService).update(eq("sub_1"), shiftCaptor.capture());
    assertEquals(epochSecondOf(LocalDate.of(2030, 1, 1)), shiftCaptor.getValue().getTrialEnd());
    assertEquals(
        SubscriptionUpdateParams.ProrationBehavior.NONE,
        shiftCaptor.getValue().getProrationBehavior());
    var scheduleCaptor = ArgumentCaptor.forClass(SubscriptionScheduleUpdateParams.class);
    verify(scheduleService).update(eq("sub_sched_1"), scheduleCaptor.capture());
    var phases = scheduleCaptor.getValue().getPhases();
    assertEquals(epochSecondOf(LocalDate.of(2030, 1, 1)), phases.get(0).getEndDate());
    assertEquals(epochSecondOf(LocalDate.of(2030, 1, 1)), phases.get(0).getTrialEnd());
    assertEquals(epochSecondOf(LocalDate.of(2030, 2, 1)), phases.get(1).getEndDate());
    assertEquals(epochSecondOf(LocalDate.of(2030, 6, 1)), phases.getLast().getEndDate());
    assertEquals(6, phases.size());
    assertNull(phases.get(1).getTrialEnd());
  }

  @Test
  void shifts_mid_month_billing_to_following_calendar_month_start() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var midMonth = monthlySubscription("sub_1", true);
    midMonth.setCurrentPeriodEnd(epochSecondOf(PERIOD_END.plusDays(14)));
    givenSubscriptions(midMonth);

    subject.align(USER_ID, false);

    var shiftCaptor = ArgumentCaptor.forClass(SubscriptionUpdateParams.class);
    verify(subscriptionService).update(eq("sub_1"), shiftCaptor.capture());
    assertEquals(epochSecondOf(LocalDate.of(2030, 2, 1)), shiftCaptor.getValue().getTrialEnd());
  }

  @Test
  void dry_run_reports_shift_without_writing_on_stripe() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var midMonth = monthlySubscription("sub_1", true);
    midMonth.setCurrentPeriodEnd(epochSecondOf(PERIOD_END.plusDays(14)));
    givenSubscriptions(midMonth);

    var outcomes = subject.align(USER_ID, true);

    assertEquals(Map.of("sub_1", SHIFTED_TO_CALENDAR_MONTH), outcomes);
    verifyNoInteractions(scheduleService, subscriptionService);
  }

  @Test
  void cancels_at_period_end_instead_of_shifting_when_commitment_ends_before_next_month_start()
      throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 1, 20));
    var midMonth = monthlySubscription("sub_1", true);
    midMonth.setCurrentPeriodEnd(epochSecondOf(PERIOD_END.plusDays(14)));
    givenSubscriptions(midMonth);

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_1", CANCELLED_AT_PERIOD_END), outcomes);
    var captor = ArgumentCaptor.forClass(SubscriptionUpdateParams.class);
    verify(subscriptionService).update(eq("sub_1"), captor.capture());
    assertTrue(captor.getValue().getCancelAtPeriodEnd());
    assertNull(captor.getValue().getTrialEnd());
  }

  @Test
  void does_nothing_when_user_has_no_stripe_customer() {
    var user = mock(User.class);
    when(user.getUserSubscriptionId()).thenReturn(null);
    when(userRepository.getById("no_customer_user")).thenReturn(user);

    assertTrue(subject.align("no_customer_user", false).isEmpty());
    verifyNoInteractions(commitmentRepository, stripeSubscriptionService);
  }

  @Test
  void skips_subscription_without_current_period_end() throws Exception {
    givenCommitmentEndingOn(LocalDate.of(2030, 6, 15));
    var noPeriodEnd = monthlySubscription("sub_no_period_end", true);
    noPeriodEnd.setCurrentPeriodEnd(null);
    givenSubscriptions(noPeriodEnd);

    var outcomes = subject.align(USER_ID, false);

    assertEquals(Map.of("sub_no_period_end", SKIPPED_NOT_BILLED_ON_CALENDAR_MONTHS), outcomes);
  }

  @Test
  void ignores_commitment_without_end_datetime() throws Exception {
    var open = UserSubscriptionCommitment.builder().id(COMMITMENT_ID).build();
    when(commitmentRepository.findAllByUserId(USER_ID)).thenReturn(List.of(open));

    assertTrue(subject.align(USER_ID, false).isEmpty());
    verify(stripeSubscriptionService, never()).getStripeSubscriptionsFromStripeCustomerId(any());
  }

  @Test
  void ignores_commitment_already_ended() throws Exception {
    var ended =
        UserSubscriptionCommitment.builder()
            .id(COMMITMENT_ID)
            .commitmentEndDatetime(Instant.now().minusSeconds(3600))
            .build();
    when(commitmentRepository.findAllByUserId(USER_ID)).thenReturn(List.of(ended));

    assertTrue(subject.align(USER_ID, false).isEmpty());
  }

  @Test
  void finds_users_with_running_commitment() {
    when(commitmentRepository.findUserIdsWithCommitmentEndingAfter(any()))
        .thenReturn(List.of(USER_ID));

    assertEquals(List.of(USER_ID), subject.findUserIdsToAlign());
  }

  private void givenCommitmentEndingOn(LocalDate end) {
    when(commitmentRepository.findAllByUserId(USER_ID))
        .thenReturn(
            List.of(
                UserSubscriptionCommitment.builder()
                    .id(COMMITMENT_ID)
                    .userId(USER_ID)
                    .commitmentEndDatetime(end.atStartOfDay(PARIS).toInstant())
                    .build()));
  }

  private void givenSubscriptions(Subscription... subscriptions) throws Exception {
    when(stripeSubscriptionService.getStripeSubscriptionsFromStripeCustomerId(CUSTOMER_ID))
        .thenReturn(List.of(subscriptions));
  }

  private static Subscription monthlySubscription(String id, boolean activePrice) {
    var recurring = new Price.Recurring();
    recurring.setInterval("month");
    recurring.setIntervalCount(1L);
    var price = new Price();
    price.setId("price_1");
    price.setActive(activePrice);
    price.setCurrency("eur");
    price.setProduct("prod_1");
    price.setUnitAmount(2_400L);
    price.setRecurring(recurring);
    var item = new SubscriptionItem();
    item.setPrice(price);
    item.setQuantity(1L);
    var items = new SubscriptionItemCollection();
    items.setData(List.of(item));
    var subscription = new Subscription();
    subscription.setId(id);
    subscription.setStatus("active");
    subscription.setItems(items);
    subscription.setCancelAtPeriodEnd(false);
    subscription.setCurrentPeriodEnd(epochSecondOf(PERIOD_END));
    return subscription;
  }

  private static long epochSecondOf(LocalDate date) {
    return date.atStartOfDay(PARIS).toEpochSecond();
  }
}
