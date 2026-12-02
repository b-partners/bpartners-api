package app.bpartners.api.integration;

import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SCHEDULED;
import static app.bpartners.api.service.subscription.CalendarAlignmentOutcome.SHIFTED_TO_CALENDAR_MONTH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import app.bpartners.api.model.User;
import app.bpartners.api.model.UserSubscriptionCommitment;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.UserSubscriptionCommitmentJpaRepository;
import app.bpartners.api.service.subscription.StripeSubscriptionService;
import app.bpartners.api.service.subscription.SubscriptionCalendarAlignmentService;
import com.stripe.StripeClient;
import com.stripe.model.Customer;
import com.stripe.model.Invoice;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionSchedule;
import com.stripe.model.testhelpers.TestClock;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.CustomerUpdateParams;
import com.stripe.param.InvoiceListParams;
import com.stripe.param.PaymentMethodAttachParams;
import com.stripe.param.ProductCreateParams;
import com.stripe.param.SubscriptionCreateParams;
import com.stripe.param.SubscriptionListParams;
import com.stripe.param.SubscriptionScheduleListParams;
import com.stripe.param.testhelpers.TestClockAdvanceParams;
import com.stripe.param.testhelpers.TestClockCreateParams;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

// @Disabled("Local use only: needs a Stripe test-mode key in STRIPE_PRIVATE_API_KEY")
class SubscriptionCalendarAlignmentLocalIT {
  private static final String API_KEY_ENV = "STRIPE_PRIVATE_API_KEY";
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final String USER_ID = "user_id";
  private static final long POLL_INTERVAL_MILLIS = 2_000L;
  private static final int POLL_MAX_ATTEMPTS = 90;

  @SneakyThrows
  @Test
  void new_subscription_is_billed_on_the_first_and_stops_after_last_full_month_before_commitment() {
    var stripe = stripeTestClient();
    var anchorDate = LocalDate.now(PARIS).withDayOfMonth(1).plusMonths(1);
    var commitmentEndDate = anchorDate.plusMonths(11).plusDays(8);
    var expectedStopDate = commitmentEndDate.withDayOfMonth(1);
    var expectedLastInvoiceDate = expectedStopDate.minusMonths(1);
    var clock = createClock(stripe);
    try {
      var customer = createCustomerWithCard(stripe, clock.getId());
      createMonthlySubscription(stripe, customer.getId(), epochSecondOf(anchorDate));

      var outcomes =
          alignmentServiceFor(stripe, customer.getId(), commitmentEndDate).align(USER_ID, false);

      assertEquals(1, outcomes.size());
      assertEquals(SCHEDULED, outcomes.values().iterator().next());
      var phases = onlyScheduleOf(stripe, customer.getId()).getPhases();
      assertEquals(epochSecondOf(anchorDate), phases.get(0).getEndDate());
      assertEquals(epochSecondOf(expectedStopDate), phases.get(1).getEndDate());

      advanceClockMonthByMonth(stripe, clock.getId(), expectedStopDate.plusDays(2));

      assertEquals("canceled", onlySubscriptionOf(stripe, customer.getId()).getStatus());
      var recurringInvoiceDates =
          invoiceDates(stripe, customer.getId()).stream()
              .filter(date -> !date.isBefore(anchorDate))
              .toList();
      assertEquals(expectedMonthStarts(anchorDate, expectedLastInvoiceDate), recurringInvoiceDates);
      assertTrue(
          recurringInvoiceDates.stream().noneMatch(date -> !date.isBefore(expectedStopDate)),
          "No invoice must be issued on or after the stop date " + expectedStopDate);
    } finally {
      stripe.testHelpers().testClocks().delete(clock.getId());
    }
  }

  @SneakyThrows
  @Test
  void mid_month_subscription_is_shifted_to_the_first_without_extra_invoice_then_stops() {
    assumeTrue(
        LocalDate.now(PARIS).getDayOfMonth() != 1,
        "A subscription created on the 1st already renews on a 1st");
    var stripe = stripeTestClient();
    var clock = createClock(stripe);
    try {
      var customer = createCustomerWithCard(stripe, clock.getId());
      var created = createMonthlySubscription(stripe, customer.getId(), null);
      var periodEndDate =
          Instant.ofEpochSecond(created.getCurrentPeriodEnd()).atZone(PARIS).toLocalDate();
      var shiftDate = periodEndDate.withDayOfMonth(1).plusMonths(1);
      var commitmentEndDate = shiftDate.plusMonths(10).plusDays(8);
      var expectedStopDate = commitmentEndDate.withDayOfMonth(1);
      var expectedLastInvoiceDate = expectedStopDate.minusMonths(1);

      var outcomes =
          alignmentServiceFor(stripe, customer.getId(), commitmentEndDate).align(USER_ID, false);

      assertEquals(1, outcomes.size());
      assertEquals(SHIFTED_TO_CALENDAR_MONTH, outcomes.values().iterator().next());
      var shifted = onlySubscriptionOf(stripe, customer.getId());
      assertEquals(epochSecondOf(shiftDate), shifted.getTrialEnd());
      assertEquals(epochSecondOf(shiftDate), shifted.getCurrentPeriodEnd());
      var phases = onlyScheduleOf(stripe, customer.getId()).getPhases();
      assertEquals(epochSecondOf(shiftDate), phases.get(0).getEndDate());
      assertEquals(epochSecondOf(expectedStopDate), phases.get(1).getEndDate());

      advanceClockMonthByMonth(stripe, clock.getId(), expectedStopDate.plusDays(2));

      assertEquals("canceled", onlySubscriptionOf(stripe, customer.getId()).getStatus());
      var allInvoiceDates = invoiceDates(stripe, customer.getId());
      assertEquals(
          1,
          chargedInvoiceDates(stripe, customer.getId()).stream()
              .filter(date -> date.isBefore(shiftDate))
              .count(),
          "Only the initial invoice may charge before the shift date "
              + shiftDate
              + ", invoices="
              + invoiceSummaries(stripe, customer.getId()));
      var recurringInvoiceDates =
          allInvoiceDates.stream().filter(date -> !date.isBefore(shiftDate)).toList();
      assertEquals(expectedMonthStarts(shiftDate, expectedLastInvoiceDate), recurringInvoiceDates);
    } finally {
      stripe.testHelpers().testClocks().delete(clock.getId());
    }
  }

  private static StripeClient stripeTestClient() {
    var apiKey = System.getenv(API_KEY_ENV);
    assumeTrue(apiKey != null && apiKey.contains("_test_"), "A Stripe test-mode key is required");
    return StripeClient.builder().setApiKey(apiKey).build();
  }

  @SneakyThrows
  private static TestClock createClock(StripeClient stripe) {
    return stripe
        .testHelpers()
        .testClocks()
        .create(
            TestClockCreateParams.builder()
                .setFrozenTime(Instant.now().getEpochSecond())
                .setName("calendar-alignment-it")
                .build());
  }

  @SneakyThrows
  private static Customer createCustomerWithCard(StripeClient stripe, String clockId) {
    var customer =
        stripe.customers().create(CustomerCreateParams.builder().setTestClock(clockId).build());
    var paymentMethod =
        stripe
            .paymentMethods()
            .attach(
                "pm_card_visa",
                PaymentMethodAttachParams.builder().setCustomer(customer.getId()).build());
    stripe
        .customers()
        .update(
            customer.getId(),
            CustomerUpdateParams.builder()
                .setInvoiceSettings(
                    CustomerUpdateParams.InvoiceSettings.builder()
                        .setDefaultPaymentMethod(paymentMethod.getId())
                        .build())
                .build());
    return customer;
  }

  @SneakyThrows
  private static Subscription createMonthlySubscription(
      StripeClient stripe, String customerId, Long billingCycleAnchor) {
    var product =
        stripe
            .products()
            .create(ProductCreateParams.builder().setName("calendar-alignment-it").build());
    var params =
        SubscriptionCreateParams.builder()
            .setCustomer(customerId)
            .addItem(
                SubscriptionCreateParams.Item.builder()
                    .setPriceData(
                        SubscriptionCreateParams.Item.PriceData.builder()
                            .setCurrency("eur")
                            .setProduct(product.getId())
                            .setUnitAmount(2_400L)
                            .setRecurring(
                                SubscriptionCreateParams.Item.PriceData.Recurring.builder()
                                    .setInterval(
                                        SubscriptionCreateParams.Item.PriceData.Recurring.Interval
                                            .MONTH)
                                    .build())
                            .build())
                    .build());
    if (billingCycleAnchor != null) {
      params
          .setBillingCycleAnchor(billingCycleAnchor)
          .setProrationBehavior(SubscriptionCreateParams.ProrationBehavior.CREATE_PRORATIONS);
    }
    return stripe.subscriptions().create(params.build());
  }

  @SneakyThrows
  private static Subscription onlySubscriptionOf(StripeClient stripe, String customerId) {
    var subscriptions =
        stripe
            .subscriptions()
            .list(
                SubscriptionListParams.builder()
                    .setCustomer(customerId)
                    .setStatus(SubscriptionListParams.Status.ALL)
                    .build())
            .getData();
    assertEquals(1, subscriptions.size());
    return subscriptions.getFirst();
  }

  @SneakyThrows
  private static SubscriptionSchedule onlyScheduleOf(StripeClient stripe, String customerId) {
    var schedules =
        stripe
            .subscriptionSchedules()
            .list(SubscriptionScheduleListParams.builder().setCustomer(customerId).build())
            .getData();
    assertEquals(1, schedules.size());
    return schedules.getFirst();
  }

  private static SubscriptionCalendarAlignmentService alignmentServiceFor(
      StripeClient stripe, String customerId, LocalDate commitmentEndDate) {
    UserRepository userRepository = mock();
    UserSubscriptionCommitmentJpaRepository commitmentRepository = mock();
    when(userRepository.getById(USER_ID))
        .thenReturn(User.builder().id(USER_ID).userSubscriptionId(customerId).build());
    when(commitmentRepository.findAllByUserId(USER_ID))
        .thenReturn(
            List.of(
                UserSubscriptionCommitment.builder()
                    .id("commitment_id")
                    .userId(USER_ID)
                    .commitmentEndDatetime(commitmentEndDate.atStartOfDay(PARIS).toInstant())
                    .build()));
    return new SubscriptionCalendarAlignmentService(
        stripe, userRepository, commitmentRepository, new StripeSubscriptionService(stripe));
  }

  @SneakyThrows
  private static void advanceClockMonthByMonth(
      StripeClient stripe, String clockId, LocalDate target) {
    var targetInstant = target.atTime(12, 0).atZone(PARIS).toInstant();
    var current = Instant.now();
    while (current.isBefore(targetInstant)) {
      var next = current.plus(Duration.ofDays(28));
      current = next.isAfter(targetInstant) ? targetInstant : next;
      stripe
          .testHelpers()
          .testClocks()
          .advance(
              clockId,
              TestClockAdvanceParams.builder().setFrozenTime(current.getEpochSecond()).build());
      waitUntilReady(stripe, clockId);
    }
  }

  @SneakyThrows
  private static void waitUntilReady(StripeClient stripe, String clockId) {
    for (var attempt = 0; attempt < POLL_MAX_ATTEMPTS; attempt++) {
      if ("ready".equals(stripe.testHelpers().testClocks().retrieve(clockId).getStatus())) {
        return;
      }
      Thread.sleep(POLL_INTERVAL_MILLIS);
    }
    throw new IllegalStateException("Test clock " + clockId + " did not become ready in time");
  }

  @SneakyThrows
  private static List<String> invoiceSummaries(StripeClient stripe, String customerId) {
    return stripe
        .invoices()
        .list(InvoiceListParams.builder().setCustomer(customerId).setLimit(100L).build())
        .getData()
        .stream()
        .sorted(Comparator.comparing(Invoice::getCreated))
        .map(
            invoice ->
                Instant.ofEpochSecond(invoice.getCreated()).atZone(PARIS).toLocalDateTime()
                    + " reason="
                    + invoice.getBillingReason()
                    + " amountDue="
                    + invoice.getAmountDue()
                    + " status="
                    + invoice.getStatus())
        .toList();
  }

  @SneakyThrows
  private static List<LocalDate> chargedInvoiceDates(StripeClient stripe, String customerId) {
    return stripe
        .invoices()
        .list(InvoiceListParams.builder().setCustomer(customerId).setLimit(100L).build())
        .getData()
        .stream()
        .filter(invoice -> invoice.getAmountDue() > 0)
        .map(Invoice::getCreated)
        .map(Instant::ofEpochSecond)
        .map(created -> created.plus(Duration.ofHours(12)).atZone(PARIS).toLocalDate())
        .sorted()
        .toList();
  }

  @SneakyThrows
  private static List<LocalDate> invoiceDates(StripeClient stripe, String customerId) {
    return stripe
        .invoices()
        .list(InvoiceListParams.builder().setCustomer(customerId).setLimit(100L).build())
        .getData()
        .stream()
        .map(Invoice::getCreated)
        .map(Instant::ofEpochSecond)
        .map(created -> created.plus(Duration.ofHours(12)).atZone(PARIS).toLocalDate())
        .sorted()
        .toList();
  }

  private static List<LocalDate> expectedMonthStarts(LocalDate first, LocalDate last) {
    var dates = new ArrayList<LocalDate>();
    for (var date = first; !date.isAfter(last); date = date.plusMonths(1)) {
      dates.add(date);
    }
    return dates;
  }

  private static long epochSecondOf(LocalDate date) {
    return date.atStartOfDay(PARIS).toEpochSecond();
  }
}
