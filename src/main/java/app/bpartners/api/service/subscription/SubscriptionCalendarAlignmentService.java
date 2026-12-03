package app.bpartners.api.service.subscription;

import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.CANCELLED_AT_PERIOD_END;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SCHEDULED;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SHIFTED_TO_CALENDAR_MONTH;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_CANCELLATION_PENDING;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_MANAGED_BY_SCHEDULE;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_NOT_ACTIVE;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_NOT_BILLED_ON_CALENDAR_MONTHS;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SKIPPED_YEARLY;
import static app.bpartners.api.service.subscription.SubscriptionUpgradeInvoicingService.lastFullMonthEnd;
import static java.time.Instant.now;

import app.bpartners.api.model.UserSubscriptionCommitment;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.UserSubscriptionCommitmentJpaRepository;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.Price;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import com.stripe.param.SubscriptionScheduleCreateParams;
import com.stripe.param.SubscriptionScheduleUpdateParams;
import com.stripe.param.SubscriptionScheduleUpdateParams.Phase;
import com.stripe.param.SubscriptionUpdateParams;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionCalendarAlignmentService {
  public static final String CALENDAR_ALIGNED_METADATA_KEY = "calendar_aligned";
  public static final String COMMITMENT_METADATA_KEY = "user_subscription_commitment_id";
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final int MAX_SCHEDULE_PHASES = 10;
  private static final String ACTIVE_STATUS = "active";
  private static final String STRIPE_YEARLY_INTERVAL = "year";

  private final StripeClient stripeClient;
  private final UserRepository userRepository;
  private final UserSubscriptionCommitmentJpaRepository commitmentRepository;
  private final StripeSubscriptionService stripeSubscriptionService;

  public List<String> findUserIdsToAlign() {
    return commitmentRepository.findUserIdsWithCommitmentEndingAfter(now());
  }

  @SneakyThrows
  public Map<String, CalendarAlignmentOutcome> align(String userId, boolean dryRun) {
    var user = userRepository.getById(userId);
    if (user.getUserSubscriptionId() == null) {
      log.info("User(id={}) has no Stripe customer, nothing to align", userId);
      return Map.of();
    }
    var commitment = activeCommitmentOf(userId);
    if (commitment.isEmpty()) {
      log.info("User(id={}) has no active commitment, nothing to align", userId);
      return Map.of();
    }
    var endExclusive = endExclusiveOf(commitment.get());
    var outcomes = new LinkedHashMap<String, CalendarAlignmentOutcome>();
    for (var stripeSubscription :
        stripeSubscriptionService.getStripeSubscriptionsFromStripeCustomerId(
            user.getUserSubscriptionId())) {
      var outcome = align(stripeSubscription, commitment.get(), endExclusive, dryRun);
      log.info(
          "{}Stripe Subscription(id={}) of User(id={}) -> {} (commitment end={}, stop={})",
          dryRun ? "[dry-run] " : "",
          stripeSubscription.getId(),
          userId,
          outcome,
          commitment.get().getCommitmentEndDatetime(),
          endExclusive.minusDays(1));
      outcomes.put(stripeSubscription.getId(), outcome);
    }
    return outcomes;
  }

  private CalendarAlignmentOutcome align(
      Subscription stripeSubscription,
      UserSubscriptionCommitment commitment,
      LocalDate endExclusive,
      boolean dryRun)
      throws StripeException {
    if (!ACTIVE_STATUS.equals(stripeSubscription.getStatus())) {
      return SKIPPED_NOT_ACTIVE;
    }
    if (isYearly(stripeSubscription)) {
      return SKIPPED_YEARLY;
    }
    if (Boolean.TRUE.equals(stripeSubscription.getCancelAtPeriodEnd())
        || stripeSubscription.getCancelAt() != null) {
      return SKIPPED_CANCELLATION_PENDING;
    }
    if (stripeSubscription.getSchedule() != null) {
      return SKIPPED_MANAGED_BY_SCHEDULE;
    }
    if (stripeSubscription.getCurrentPeriodEnd() == null) {
      return SKIPPED_NOT_BILLED_ON_CALENDAR_MONTHS;
    }
    var firstCalendarMonthStart = calendarMonthStartOf(stripeSubscription.getCurrentPeriodEnd());
    if (firstCalendarMonthStart.isPresent()) {
      return alignOnCalendarMonth(
          stripeSubscription, commitment, firstCalendarMonthStart.get(), endExclusive, dryRun);
    }
    var shiftTarget = nextCalendarMonthStartOf(stripeSubscription.getCurrentPeriodEnd());
    if (!endExclusive.isAfter(shiftTarget)) {
      if (!dryRun) {
        cancelAtPeriodEnd(stripeSubscription, commitment);
      }
      return CANCELLED_AT_PERIOD_END;
    }
    if (!dryRun) {
      shiftToCalendarMonth(stripeSubscription, commitment, shiftTarget);
      schedule(
          stripeSubscription,
          commitment,
          epochSecondOf(shiftTarget),
          epochSecondOf(shiftTarget),
          endExclusive);
    }
    return SHIFTED_TO_CALENDAR_MONTH;
  }

  private CalendarAlignmentOutcome alignOnCalendarMonth(
      Subscription stripeSubscription,
      UserSubscriptionCommitment commitment,
      LocalDate firstCalendarMonthStart,
      LocalDate endExclusive,
      boolean dryRun)
      throws StripeException {
    if (!endExclusive.isAfter(firstCalendarMonthStart)) {
      if (!dryRun) {
        cancelAtPeriodEnd(stripeSubscription, commitment);
      }
      return CANCELLED_AT_PERIOD_END;
    }
    if (!dryRun) {
      schedule(
          stripeSubscription,
          commitment,
          stripeSubscription.getCurrentPeriodEnd(),
          null,
          endExclusive);
    }
    return SCHEDULED;
  }

  private void shiftToCalendarMonth(
      Subscription stripeSubscription,
      UserSubscriptionCommitment commitment,
      LocalDate calendarMonthStart)
      throws StripeException {
    stripeClient
        .subscriptions()
        .update(
            stripeSubscription.getId(),
            SubscriptionUpdateParams.builder()
                .setTrialEnd(epochSecondOf(calendarMonthStart))
                .setProrationBehavior(SubscriptionUpdateParams.ProrationBehavior.NONE)
                .putMetadata(CALENDAR_ALIGNED_METADATA_KEY, "true")
                .putMetadata(COMMITMENT_METADATA_KEY, commitment.getId())
                .build());
  }

  private void cancelAtPeriodEnd(
      Subscription stripeSubscription, UserSubscriptionCommitment commitment)
      throws StripeException {
    stripeClient
        .subscriptions()
        .update(
            stripeSubscription.getId(),
            SubscriptionUpdateParams.builder()
                .setCancelAtPeriodEnd(true)
                .setProrationBehavior(SubscriptionUpdateParams.ProrationBehavior.NONE)
                .putMetadata(CALENDAR_ALIGNED_METADATA_KEY, "true")
                .putMetadata(COMMITMENT_METADATA_KEY, commitment.getId())
                .build());
  }

  private void schedule(
      Subscription stripeSubscription,
      UserSubscriptionCommitment commitment,
      long firstPhaseEndEpochSecond,
      Long firstPhaseTrialEndEpochSecond,
      LocalDate endExclusive)
      throws StripeException {
    var schedule =
        stripeClient
            .subscriptionSchedules()
            .create(
                SubscriptionScheduleCreateParams.builder()
                    .setFromSubscription(stripeSubscription.getId())
                    .build());
    var items = phaseItemsOf(stripeSubscription);
    var firstPhase =
        Phase.builder()
            .addAllItem(items)
            .setStartDate(schedule.getPhases().getFirst().getStartDate())
            .setEndDate(firstPhaseEndEpochSecond)
            .setProrationBehavior(Phase.ProrationBehavior.NONE);
    if (firstPhaseTrialEndEpochSecond != null) {
      firstPhase.setTrialEnd(firstPhaseTrialEndEpochSecond);
    }
    var update =
        SubscriptionScheduleUpdateParams.builder()
            .setEndBehavior(SubscriptionScheduleUpdateParams.EndBehavior.CANCEL)
            .setProrationBehavior(SubscriptionScheduleUpdateParams.ProrationBehavior.NONE)
            .addPhase(firstPhase.build())
            .putMetadata(CALENDAR_ALIGNED_METADATA_KEY, "true")
            .putMetadata(COMMITMENT_METADATA_KEY, commitment.getId());
    var firstMonthStart =
        Instant.ofEpochSecond(firstPhaseEndEpochSecond).atZone(PARIS).toLocalDate();
    var monthPhaseCount = 0;
    for (var monthStart = firstMonthStart;
        monthStart.isBefore(endExclusive);
        monthStart = monthStart.plusMonths(1)) {
      monthPhaseCount++;
      var monthEndExclusive = monthStart.plusMonths(1);
      var isLastAllowedPhase = monthPhaseCount == MAX_SCHEDULE_PHASES - 1;
      if (isLastAllowedPhase || monthEndExclusive.isAfter(endExclusive)) {
        monthEndExclusive = endExclusive;
      }
      update.addPhase(monthPhaseOf(items, monthEndExclusive));
      if (!monthEndExclusive.equals(monthStart.plusMonths(1))) {
        break;
      }
    }
    stripeClient.subscriptionSchedules().update(schedule.getId(), update.build());
  }

  private static Phase monthPhaseOf(List<Phase.Item> items, LocalDate monthEndExclusive) {
    return Phase.builder()
        .addAllItem(items)
        .setEndDate(epochSecondOf(monthEndExclusive))
        .setBillingCycleAnchor(Phase.BillingCycleAnchor.PHASE_START)
        .setProrationBehavior(Phase.ProrationBehavior.NONE)
        .build();
  }

  private static List<Phase.Item> phaseItemsOf(Subscription stripeSubscription) {
    return stripeSubscription.getItems().getData().stream()
        .map(SubscriptionCalendarAlignmentService::phaseItemOf)
        .toList();
  }

  private static Phase.Item phaseItemOf(SubscriptionItem item) {
    var price = item.getPrice();
    var builder = Phase.Item.builder().setQuantity(item.getQuantity());
    if (Boolean.TRUE.equals(price.getActive())) {
      return builder.setPrice(price.getId()).build();
    }
    return builder.setPriceData(priceDataOf(price)).build();
  }

  private static Phase.Item.PriceData priceDataOf(Price price) {
    return Phase.Item.PriceData.builder()
        .setCurrency(price.getCurrency())
        .setProduct(price.getProduct())
        .setUnitAmount(price.getUnitAmount())
        .setRecurring(
            Phase.Item.PriceData.Recurring.builder()
                .setInterval(Phase.Item.PriceData.Recurring.Interval.MONTH)
                .setIntervalCount(price.getRecurring().getIntervalCount())
                .build())
        .build();
  }

  private static boolean isYearly(Subscription stripeSubscription) {
    return stripeSubscription.getItems().getData().stream()
        .map(SubscriptionItem::getPrice)
        .map(Price::getRecurring)
        .anyMatch(
            recurring ->
                recurring != null && STRIPE_YEARLY_INTERVAL.equals(recurring.getInterval()));
  }

  private static LocalDate nextCalendarMonthStartOf(Long periodEndEpochSecond) {
    var date = Instant.ofEpochSecond(periodEndEpochSecond).atZone(PARIS).toLocalDate();
    return date.withDayOfMonth(1).plusMonths(1);
  }

  private static Optional<LocalDate> calendarMonthStartOf(Long periodEndEpochSecond) {
    var date = Instant.ofEpochSecond(periodEndEpochSecond).atZone(PARIS).toLocalDate();
    return date.getDayOfMonth() == 1 ? Optional.of(date) : Optional.empty();
  }

  private Optional<UserSubscriptionCommitment> activeCommitmentOf(String userId) {
    var now = now();
    return commitmentRepository.findAllByUserId(userId).stream()
        .filter(commitment -> !commitment.isExpired())
        .filter(commitment -> commitment.getCommitmentEndDatetime() != null)
        .filter(commitment -> commitment.getCommitmentEndDatetime().isAfter(now))
        .max(Comparator.comparing(UserSubscriptionCommitment::getCommitmentEndDatetime));
  }

  private static LocalDate endExclusiveOf(UserSubscriptionCommitment commitment) {
    return lastFullMonthEnd(commitment.getCommitmentEndDatetime().atZone(PARIS).toLocalDate())
        .plusDays(1);
  }

  private static long epochSecondOf(LocalDate date) {
    return date.atStartOfDay(PARIS).toEpochSecond();
  }
}
