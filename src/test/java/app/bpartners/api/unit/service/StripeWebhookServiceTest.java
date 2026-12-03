package app.bpartners.api.unit.service;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.SubscriptionCalendarAlignmentRequested;
import app.bpartners.api.endpoint.event.model.SubscriptionPaymentFailureNotificationRequested;
import app.bpartners.api.endpoint.event.model.UserDefaultPaymentMethodBackfillRequested;
import app.bpartners.api.model.User;
import app.bpartners.api.model.UserSubscriptionProduct;
import app.bpartners.api.model.credit.CreditPurchase;
import app.bpartners.api.model.exception.BadRequestException;
import app.bpartners.api.model.subscription.BillingInterval;
import app.bpartners.api.model.subscription.SubscriptionPayment;
import app.bpartners.api.model.subscription.SubscriptionProduct;
import app.bpartners.api.payment.StripeConf;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.credit.CreditGrantService;
import app.bpartners.api.service.credit.CreditPurchaseService;
import app.bpartners.api.service.subscription.BilledPeriod;
import app.bpartners.api.service.subscription.ResolvedPlan;
import app.bpartners.api.service.subscription.StripePaymentMethodService;
import app.bpartners.api.service.subscription.StripeSubscriptionSyncService;
import app.bpartners.api.service.subscription.StripeWebhookService;
import app.bpartners.api.service.subscription.SubscriptionPaymentService;
import app.bpartners.api.service.subscription.SubscriptionService;
import app.bpartners.api.service.subscription.SubscriptionTerminationService;
import app.bpartners.api.service.subscription.SubscriptionUpgradeCompletionService;
import app.bpartners.api.service.subscription.UserSubscriptionProductService;
import com.stripe.model.Charge;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.Invoice;
import com.stripe.model.InvoiceLineItem;
import com.stripe.model.InvoiceLineItemCollection;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Plan;
import com.stripe.model.Price;
import com.stripe.model.Subscription;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class StripeWebhookServiceTest {
  static final String SECRET = "whsec_test";
  static final String PAYLOAD = "{}";
  static final String SIGNATURE = "sig";
  static final String CUSTOMER_ID = "cus_123";
  static final String ESSENTIAL_PRODUCT_ID = "prod_essential";
  static final Long CURRENT_PERIOD_START = 1_780_000_000L;
  static final Long REFUND_EPOCH_SECOND = 1_790_000_000L;

  StripeConf stripeConf = mock();
  UserRepository userRepository = mock();
  EventProducer eventProducer = mock();
  SubscriptionService subscriptionService = mock();
  CreditPurchaseService creditPurchaseService = mock();
  StripePaymentMethodService stripePaymentMethodService = mock();
  SubscriptionPaymentService subscriptionPaymentService = mock();
  UserSubscriptionProductService userSubscriptionProductService = mock();
  CreditGrantService creditGrantService = mock();
  SubscriptionUpgradeCompletionService subscriptionUpgradeCompletionService = mock();
  SubscriptionTerminationService subscriptionTerminationService = mock();
  StripeSubscriptionSyncService stripeSubscriptionSyncService = mock();
  StripeWebhookService subject =
      new StripeWebhookService(
          stripeConf,
          userRepository,
          eventProducer,
          subscriptionService,
          creditPurchaseService,
          stripePaymentMethodService,
          subscriptionPaymentService,
          userSubscriptionProductService,
          creditGrantService,
          subscriptionUpgradeCompletionService,
          subscriptionTerminationService,
          stripeSubscriptionSyncService);

  @BeforeEach
  void setUp() {
    when(stripeConf.getWebhookSecret()).thenReturn(SECRET);
  }

  private Event givenEvent(String type, String subscriptionStatus) {
    return givenEvent(type, subscriptionStatus, false);
  }

  private Event givenEvent(String type, String subscriptionStatus, boolean cancelAtPeriodEnd) {
    var subscription = mock(Subscription.class);
    lenient().when(subscription.getCurrentPeriodStart()).thenReturn(CURRENT_PERIOD_START);
    lenient().when(subscription.getStatus()).thenReturn(subscriptionStatus);
    lenient().when(subscription.getCancelAtPeriodEnd()).thenReturn(cancelAtPeriodEnd);
    lenient().when(subscription.getCustomer()).thenReturn(CUSTOMER_ID);
    var deserializer = mock(EventDataObjectDeserializer.class);
    lenient().when(deserializer.getObject()).thenReturn(Optional.of(subscription));
    var event = mock(Event.class);
    when(event.getType()).thenReturn(type);
    lenient().when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    return event;
  }

  @Test
  void subscription_deleted_terminates_the_subscription_and_credits_it() {
    var subscription = mock(Subscription.class);
    when(subscription.getId()).thenReturn("sub_1");
    when(subscription.getCustomer()).thenReturn(CUSTOMER_ID);
    when(subscription.getEndedAt()).thenReturn(1_790_000_000L);
    when(subscription.getCurrentPeriodEnd()).thenReturn(1_790_000_000L);
    var user = User.builder().id("user_id").build();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(user));
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.of(subscription));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("customer.subscription.deleted");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionTerminationService)
        .terminateCancelledSubscription(
            "sub_1",
            user,
            java.time.Instant.ofEpochSecond(1_790_000_000L),
            java.time.LocalDate.of(2026, 9, 21));
  }

  private Event givenSubscriptionDeletedEvent(
      Subscription subscription, EventDataObjectDeserializer deserializer, Long eventCreated) {
    var event = mock(Event.class);
    when(event.getType()).thenReturn("customer.subscription.deleted");
    lenient().when(event.getCreated()).thenReturn(eventCreated);
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    return event;
  }

  private Subscription deletedSubscription(Long endedAt, Long currentPeriodEnd) {
    var subscription = mock(Subscription.class);
    lenient().when(subscription.getId()).thenReturn("sub_1");
    lenient().when(subscription.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(subscription.getEndedAt()).thenReturn(endedAt);
    lenient().when(subscription.getCurrentPeriodEnd()).thenReturn(currentPeriodEnd);
    return subscription;
  }

  private EventDataObjectDeserializer deserializerOf(Subscription subscription) {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.of(subscription));
    return deserializer;
  }

  private void handleDeleted(Event event) {
    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }
  }

  @Test
  void subscription_deleted_falls_back_to_event_creation_when_ended_at_is_missing() {
    var user = User.builder().id("user_id").build();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(user));
    var subscription = deletedSubscription(null, null);

    handleDeleted(
        givenSubscriptionDeletedEvent(subscription, deserializerOf(subscription), 1_790_000_000L));

    verify(subscriptionTerminationService)
        .terminateCancelledSubscription(
            "sub_1",
            user,
            java.time.Instant.ofEpochSecond(1_790_000_000L),
            java.time.LocalDate.of(2026, 9, 21));
  }

  @Test
  void subscription_deleted_falls_back_to_now_when_no_date_is_available() {
    var user = User.builder().id("user_id").build();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(user));
    var subscription = deletedSubscription(null, null);

    handleDeleted(givenSubscriptionDeletedEvent(subscription, deserializerOf(subscription), null));

    verify(subscriptionTerminationService)
        .terminateCancelledSubscription(
            eq("sub_1"), eq(user), any(java.time.Instant.class), any(java.time.LocalDate.class));
  }

  @Test
  void subscription_deleted_of_unknown_customer_terminates_nothing() {
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.empty());
    var subscription = deletedSubscription(1_790_000_000L, 1_790_000_000L);

    handleDeleted(givenSubscriptionDeletedEvent(subscription, deserializerOf(subscription), null));

    verifyNoInteractions(subscriptionTerminationService);
  }

  @Test
  void subscription_deleted_with_undeserializable_object_terminates_nothing() throws Exception {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.empty());
    when(deserializer.deserializeUnsafe()).thenThrow(new IllegalStateException("unknown version"));

    handleDeleted(givenSubscriptionDeletedEvent(null, deserializer, null));

    verifyNoInteractions(subscriptionTerminationService);
  }

  @Test
  void subscription_created_is_synced_with_origin_stamping() {
    var subscription = deletedSubscription(null, null);

    handleDeleted(
        givenEventOfType(
            "customer.subscription.created", subscription, deserializerOf(subscription)));

    verify(stripeSubscriptionSyncService).syncCreated(subscription);
  }

  @Test
  void dashboard_subscription_creation_requests_calendar_alignment_of_its_user() {
    var subscription = deletedSubscription(null, null);
    when(subscription.getMetadata()).thenReturn(Map.of("origin", "dashboard"));
    var user = mock(User.class);
    when(user.getId()).thenReturn("user_1");
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(user));

    handleDeleted(
        givenEventOfType(
            "customer.subscription.created", subscription, deserializerOf(subscription)));

    verify(eventProducer)
        .accept(
            List.of(
                SubscriptionCalendarAlignmentRequested.builder()
                    .userId("user_1")
                    .dryRun(false)
                    .build()));
  }

  @Test
  void subscription_creation_without_metadata_requests_no_calendar_alignment() {
    var subscription = deletedSubscription(null, null);
    when(subscription.getMetadata()).thenReturn(null);

    handleDeleted(
        givenEventOfType(
            "customer.subscription.created", subscription, deserializerOf(subscription)));

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void dashboard_subscription_creation_of_unknown_customer_requests_no_calendar_alignment() {
    var subscription = deletedSubscription(null, null);
    when(subscription.getMetadata()).thenReturn(Map.of("origin", "dashboard"));
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.empty());

    handleDeleted(
        givenEventOfType(
            "customer.subscription.created", subscription, deserializerOf(subscription)));

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void stripe_origin_subscription_creation_requests_no_calendar_alignment() {
    var subscription = deletedSubscription(null, null);
    when(subscription.getMetadata()).thenReturn(Map.of("origin", "stripe"));

    handleDeleted(
        givenEventOfType(
            "customer.subscription.created", subscription, deserializerOf(subscription)));

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void subscription_updated_is_synced_without_origin_stamping() {
    var subscription = deletedSubscription(null, null);

    handleDeleted(
        givenEventOfType(
            "customer.subscription.updated", subscription, deserializerOf(subscription)));

    verify(stripeSubscriptionSyncService).syncUpdated(subscription);
  }

  @Test
  void undeserializable_subscription_created_and_updated_are_ignored() throws Exception {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.empty());
    when(deserializer.deserializeUnsafe()).thenThrow(new IllegalStateException("unknown version"));

    handleDeleted(givenEventOfType("customer.subscription.created", null, deserializer));
    handleDeleted(givenEventOfType("customer.subscription.updated", null, deserializer));

    verifyNoInteractions(stripeSubscriptionSyncService);
  }

  private Event givenEventOfType(
      String type, Subscription subscription, EventDataObjectDeserializer deserializer) {
    var event = mock(Event.class);
    when(event.getType()).thenReturn(type);
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    return event;
  }

  @Test
  void unhandled_event_type_produces_no_event() {
    var event = givenEvent("customer.updated", "active");
    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  private Event givenInvoicePaidEvent(Invoice invoice) {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.of(invoice));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("invoice.paid");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    return event;
  }

  private Invoice givenInvoiceBilling(String stripeProductId) {
    var price = mock(Price.class);
    when(price.getProduct()).thenReturn(stripeProductId);
    var line = mock(InvoiceLineItem.class);
    when(line.getPrice()).thenReturn(price);
    var lines = mock(InvoiceLineItemCollection.class);
    when(lines.getData()).thenReturn(List.of(line));
    var invoice = mock(Invoice.class);
    lenient().when(invoice.getSubscription()).thenReturn("sub_123");
    when(invoice.getLines()).thenReturn(lines);
    return invoice;
  }

  @Test
  void invoice_paid_delegates_cancellation_and_produces_no_backfill_event() {
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService).cancelScheduledSubscriptionAfterInvoicePaid("sub_123");
    verify(subscriptionPaymentService).recordPaidStripeInvoice(invoice);
    verify(subscriptionService, never()).cancelSubscriptionImmediately(any());
    verify(eventProducer, never()).accept(anyList());
    verify(userRepository, never()).findByStripeCustomerId(any());
  }

  @Test
  void invoice_paid_of_an_upgrade_completes_it_without_touching_the_subscription_payments() {
    var invoice = mock(Invoice.class);
    when(invoice.getId()).thenReturn("in_upgrade");
    when(invoice.getMetadata()).thenReturn(Map.of("subscription_upgrade_id", "upgrade_id"));
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionUpgradeCompletionService).completeAfterPayment("upgrade_id", "in_upgrade");
    verifyNoInteractions(subscriptionPaymentService);
    verify(subscriptionService, never()).cancelScheduledSubscriptionAfterInvoicePaid(any());
    verify(subscriptionService, never()).cancelSubscriptionImmediately(any());
  }

  @Test
  void invoice_paid_without_upgrade_metadata_does_not_complete_any_upgrade() {
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(invoice.getMetadata()).thenReturn(null);
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verifyNoInteractions(subscriptionUpgradeCompletionService);
    verify(subscriptionPaymentService).recordPaidStripeInvoice(invoice);
  }

  @Test
  void invoice_paid_cancels_the_subscription_immediately_when_essential_product_is_billed() {
    when(stripeConf.getEssentialSubscriptionProductId()).thenReturn(ESSENTIAL_PRODUCT_ID);
    var invoice = givenInvoiceBilling(ESSENTIAL_PRODUCT_ID);
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService).cancelSubscriptionImmediately("sub_123");
    verify(subscriptionPaymentService, never()).recordPaidStripeInvoice(any());
  }

  @Test
  void invoice_paid_records_payment_without_cancelling_when_another_product_is_billed() {
    when(stripeConf.getEssentialSubscriptionProductId()).thenReturn(ESSENTIAL_PRODUCT_ID);
    var invoice = givenInvoiceBilling("prod_other");
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService, never()).cancelSubscriptionImmediately(any());
    verify(subscriptionPaymentService).recordPaidStripeInvoice(invoice);
  }

  @Test
  void invoice_paid_requests_the_default_payment_method_backfill_of_the_invoiced_user() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var invoice = mock(Invoice.class);
    when(invoice.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(invoice.getSubscription()).thenReturn("sub_123");
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(UserDefaultPaymentMethodBackfillRequested.builder().userId(userId).build()));
  }

  @Test
  void invoice_paid_of_an_unknown_customer_requests_no_default_payment_method_backfill() {
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.empty());
    var invoice = mock(Invoice.class);
    when(invoice.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(invoice.getSubscription()).thenReturn("sub_123");
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void invoice_paid_without_deserializable_object_is_noop() throws Exception {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.empty());
    when(deserializer.deserializeUnsafe()).thenReturn(mock(Subscription.class));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("invoice.paid");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService, never()).cancelScheduledSubscriptionAfterInvoicePaid(any());
    verify(subscriptionPaymentService, never()).recordPaidStripeInvoice(any());
  }

  private Event givenChargeRefundedEvent(Charge charge, Long createdEpochSecond) {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.of(charge));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("charge.refunded");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    lenient().when(event.getCreated()).thenReturn(createdEpochSecond);
    return event;
  }

  @Test
  void fully_refunded_charge_marks_the_subscription_payment_as_refunded() {
    var charge = mock(Charge.class);
    when(charge.getInvoice()).thenReturn("in_123");
    when(charge.getRefunded()).thenReturn(true);
    var event = givenChargeRefundedEvent(charge, REFUND_EPOCH_SECOND);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService)
        .markRefunded("in_123", Instant.ofEpochSecond(REFUND_EPOCH_SECOND));
  }

  @Test
  void partially_refunded_charge_keeps_the_subscription_payment_billed() {
    var charge = mock(Charge.class);
    when(charge.getInvoice()).thenReturn("in_123");
    when(charge.getRefunded()).thenReturn(false);
    lenient().when(charge.getAmount()).thenReturn(10_000L);
    lenient().when(charge.getAmountRefunded()).thenReturn(2_500L);
    var event = givenChargeRefundedEvent(charge, REFUND_EPOCH_SECOND);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService, never()).markRefunded(any(), any());
  }

  @Test
  void refunded_charge_without_invoice_is_noop() {
    var charge = mock(Charge.class);
    when(charge.getInvoice()).thenReturn(null);
    var event = givenChargeRefundedEvent(charge, REFUND_EPOCH_SECOND);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService, never()).markRefunded(any(), any());
  }

  @Test
  void refunded_charge_without_event_creation_date_is_refunded_now() {
    var charge = mock(Charge.class);
    when(charge.getInvoice()).thenReturn("in_123");
    when(charge.getRefunded()).thenReturn(true);
    var event = givenChargeRefundedEvent(charge, null);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService).markRefunded("in_123", null);
  }

  @Test
  void charge_refunded_carrying_another_stripe_object_is_noop() throws Exception {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.of(mock(Invoice.class)));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("charge.refunded");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService, never()).markRefunded(any(), any());
  }

  private SubscriptionPayment paidPayment(SubscriptionProduct plan) {
    return SubscriptionPayment.builder()
        .id("payment_id")
        .userId("user_id")
        .subscriptionProduct(plan)
        .billingInterval(BillingInterval.YEARLY)
        .build();
  }

  @Test
  void a_paid_subscription_grants_the_included_credits_of_its_plan() {
    var plan = SubscriptionProduct.builder().id("plan_id").name("Pro").build();
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(subscriptionPaymentService.recordPaidStripeInvoice(invoice))
        .thenReturn(Optional.of(paidPayment(plan)));
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(userSubscriptionProductService)
        .ensureActiveSubscriptionProduct("user_id", "plan_id", BillingInterval.YEARLY);
    verify(creditGrantService).grantIncludedCredits("user_id", plan);
  }

  @Test
  void a_paid_monthly_subscription_grants_the_credits_of_the_billed_month() {
    var plan = SubscriptionProduct.builder().id("plan_id").name("Pro").build();
    var octoberPeriodStart = Instant.parse("2026-09-30T22:00:00Z");
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(subscriptionPaymentService.recordPaidStripeInvoice(invoice))
        .thenReturn(
            Optional.of(
                paidPayment(plan).toBuilder()
                    .billingInterval(BillingInterval.MONTHLY)
                    .periodStartDatetime(octoberPeriodStart)
                    .build()));
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditGrantService)
        .grantIncludedCreditsOfBilledMonth("user_id", plan, octoberPeriodStart);
    verify(creditGrantService, never()).grantIncludedCredits(any(), any());
  }

  @Test
  void a_paid_monthly_subscription_without_billed_period_grants_the_current_month() {
    var plan = SubscriptionProduct.builder().id("plan_id").name("Pro").build();
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(subscriptionPaymentService.recordPaidStripeInvoice(invoice))
        .thenReturn(
            Optional.of(
                paidPayment(plan).toBuilder().billingInterval(BillingInterval.MONTHLY).build()));
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditGrantService).grantIncludedCredits("user_id", plan);
    verify(creditGrantService, never()).grantIncludedCreditsOfBilledMonth(any(), any(), any());
  }

  @Test
  void a_paid_subscription_without_resolved_plan_grants_nothing() {
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(subscriptionPaymentService.recordPaidStripeInvoice(invoice))
        .thenReturn(Optional.of(paidPayment(null)));
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(userSubscriptionProductService, never())
        .ensureActiveSubscriptionProduct(any(), any(), any());
    verify(creditGrantService, never()).grantIncludedCredits(any(), any());
  }

  @Test
  void an_invoice_without_lines_bills_no_essential_product() {
    when(stripeConf.getEssentialSubscriptionProductId()).thenReturn(ESSENTIAL_PRODUCT_ID);
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(invoice.getLines()).thenReturn(null);
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService, never()).cancelSubscriptionImmediately(any());
    verify(subscriptionPaymentService).recordPaidStripeInvoice(invoice);
  }

  @Test
  void the_billed_product_is_read_from_the_legacy_plan_when_no_price_carries_it() {
    when(stripeConf.getEssentialSubscriptionProductId()).thenReturn(ESSENTIAL_PRODUCT_ID);
    var plan = mock(Plan.class);
    when(plan.getProduct()).thenReturn(ESSENTIAL_PRODUCT_ID);
    var line = mock(InvoiceLineItem.class);
    when(line.getPlan()).thenReturn(plan);
    var lines = mock(InvoiceLineItemCollection.class);
    when(lines.getData()).thenReturn(List.of(line));
    var invoice = mock(Invoice.class);
    when(invoice.getSubscription()).thenReturn("sub_123");
    when(invoice.getLines()).thenReturn(lines);
    var event = givenInvoicePaidEvent(invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionService).cancelSubscriptionImmediately("sub_123");
  }

  @Test
  void an_undeserializable_event_object_is_noop() throws Exception {
    var deserializer = mock(EventDataObjectDeserializer.class);
    when(deserializer.getObject()).thenReturn(Optional.empty());
    when(deserializer.deserializeUnsafe()).thenThrow(new IllegalStateException("unknown version"));
    var event = mock(Event.class);
    when(event.getType()).thenReturn("invoice.paid");
    when(event.getDataObjectDeserializer()).thenReturn(deserializer);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(subscriptionPaymentService, never()).recordPaidStripeInvoice(any());
  }

  @Test
  void blank_secret_throws_bad_request() {
    when(stripeConf.getWebhookSecret()).thenReturn("");

    assertThrows(BadRequestException.class, () -> subject.handleEvent(PAYLOAD, SIGNATURE));
    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void invalid_signature_throws_bad_request() {
    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook
          .when(() -> Webhook.constructEvent(eq(PAYLOAD), eq(SIGNATURE), eq(SECRET)))
          .thenThrow(new com.stripe.exception.SignatureVerificationException("bad", SIGNATURE));

      assertThrows(BadRequestException.class, () -> subject.handleEvent(PAYLOAD, SIGNATURE));
    }
    verify(eventProducer, never()).accept(anyList());
  }

  private Event givenStripeObjectEvent(String type, Object stripeObject) {
    var deserializer = mock(EventDataObjectDeserializer.class);
    lenient()
        .when(deserializer.getObject())
        .thenReturn(Optional.of((com.stripe.model.StripeObject) stripeObject));
    var event = mock(Event.class);
    lenient().when(event.getType()).thenReturn(type);
    lenient().when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    return event;
  }

  @Test
  void payment_intent_succeeded_completes_the_credit_purchase() {
    var paymentIntent = mock(PaymentIntent.class);
    when(paymentIntent.getMetadata()).thenReturn(Map.of("credit_purchase_id", "purchase_1"));
    when(creditPurchaseService.complete("purchase_1"))
        .thenReturn(
            Optional.of(
                CreditPurchase.builder().id("purchase_1").creditTransactionId("tx_1").build()));
    var event = givenStripeObjectEvent("payment_intent.succeeded", paymentIntent);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, times(1)).complete("purchase_1");
    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void payment_intent_succeeded_without_credit_purchase_metadata_is_ignored() {
    var paymentIntent = mock(PaymentIntent.class);
    when(paymentIntent.getMetadata()).thenReturn(Map.of());
    var event = givenStripeObjectEvent("payment_intent.succeeded", paymentIntent);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, never()).complete(any());
  }

  private Session setupSession(Map<String, String> metadata, String setupIntentId) {
    var session = mock(Session.class);
    when(session.getMode()).thenReturn("setup");
    lenient().when(session.getMetadata()).thenReturn(metadata);
    lenient().when(session.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(session.getSetupIntent()).thenReturn(setupIntentId);
    return session;
  }

  @Test
  void completed_setup_session_flagged_for_replacement_replaces_the_payment_method() {
    var session = setupSession(Map.of("payment_method_replacement", "true"), "seti_1");
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(stripePaymentMethodService, times(1))
        .replaceCardPaymentMethodsFromSetupIntent(CUSTOMER_ID, "seti_1");
    verify(creditPurchaseService, never()).complete(any());
  }

  @Test
  void completed_setup_session_without_replacement_flag_keeps_the_payment_methods() {
    var session = setupSession(Map.of(), "seti_1");
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verifyNoInteractions(stripePaymentMethodService);
  }

  @Test
  void setup_session_without_setup_intent_does_not_replace_the_payment_method() {
    var session = setupSession(Map.of("payment_method_replacement", "true"), null);
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verifyNoInteractions(stripePaymentMethodService);
  }

  @Test
  void paid_checkout_session_completes_the_credit_purchase() {
    var session = mock(Session.class);
    when(session.getPaymentStatus()).thenReturn("paid");
    when(session.getMetadata()).thenReturn(Map.of("credit_purchase_id", "purchase_1"));
    when(creditPurchaseService.complete("purchase_1"))
        .thenReturn(Optional.of(CreditPurchase.builder().id("purchase_1").build()));
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, times(1)).complete("purchase_1");
  }

  @Test
  void unpaid_checkout_session_does_not_complete_the_credit_purchase() {
    var session = mock(Session.class);
    when(session.getPaymentStatus()).thenReturn("unpaid");
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, never()).complete(any());
  }

  @Test
  void payment_intent_succeeded_requests_the_default_payment_method_backfill() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var paymentIntent = mock(PaymentIntent.class);
    when(paymentIntent.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(paymentIntent.getMetadata()).thenReturn(Map.of());
    var event = givenStripeObjectEvent("payment_intent.succeeded", paymentIntent);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(UserDefaultPaymentMethodBackfillRequested.builder().userId(userId).build()));
  }

  @Test
  void paid_checkout_session_requests_the_default_payment_method_backfill() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var session = mock(Session.class);
    when(session.getPaymentStatus()).thenReturn("paid");
    when(session.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(session.getMetadata()).thenReturn(Map.of());
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(UserDefaultPaymentMethodBackfillRequested.builder().userId(userId).build()));
  }

  @Test
  void unpaid_checkout_session_requests_no_default_payment_method_backfill() {
    var session = mock(Session.class);
    when(session.getPaymentStatus()).thenReturn("unpaid");
    lenient().when(session.getCustomer()).thenReturn(CUSTOMER_ID);
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
    verify(userRepository, never()).findByStripeCustomerId(any());
  }

  @Test
  void completed_setup_session_requests_no_default_payment_method_backfill() {
    var session = setupSession(Map.of("payment_method_replacement", "true"), "seti_1");
    var event = givenStripeObjectEvent("checkout.session.completed", session);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void an_undeserializable_payment_intent_is_ignored() {
    var event = givenStripeObjectEvent("payment_intent.succeeded", mock(Invoice.class));

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, never()).complete(any());
  }

  @Test
  void an_undeserializable_checkout_session_is_ignored() {
    var event = givenStripeObjectEvent("checkout.session.completed", mock(Invoice.class));

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, never()).complete(any());
  }

  @Test
  void a_payment_intent_without_metadata_at_all_is_ignored() {
    var paymentIntent = mock(PaymentIntent.class);
    when(paymentIntent.getMetadata()).thenReturn(null);
    var event = givenStripeObjectEvent("payment_intent.succeeded", paymentIntent);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);
      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(creditPurchaseService, never()).complete(any());
  }

  static final String FAILED_INVOICE_ID = "in_failed";
  static final Long FAILED_PERIOD_START = 1_790_000_000L;
  static final Long FAILED_PERIOD_END = 1_792_591_999L;
  static final Long NEXT_PAYMENT_ATTEMPT = 1_792_000_000L;

  private Invoice givenFailedInvoice(String billingReason) {
    var invoice = mock(Invoice.class);
    lenient().when(invoice.getId()).thenReturn(FAILED_INVOICE_ID);
    lenient().when(invoice.getSubscription()).thenReturn("sub_123");
    lenient().when(invoice.getCustomer()).thenReturn(CUSTOMER_ID);
    lenient().when(invoice.getBillingReason()).thenReturn(billingReason);
    lenient().when(invoice.getAttemptCount()).thenReturn(1L);
    lenient().when(invoice.getAmountRemaining()).thenReturn(12_000L);
    lenient().when(invoice.getNextPaymentAttempt()).thenReturn(NEXT_PAYMENT_ATTEMPT);
    lenient().when(invoice.getHostedInvoiceUrl()).thenReturn("https://pay.stripe.com/in_failed");
    return invoice;
  }

  private void givenResolvedPlan(Invoice invoice, BillingInterval billingInterval) {
    var plan = SubscriptionProduct.builder().id("plan_id").name("Pro").build();
    lenient()
        .when(subscriptionPaymentService.resolvePlanFromStripe(invoice))
        .thenReturn(new ResolvedPlan(plan, billingInterval));
    lenient()
        .when(subscriptionPaymentService.billedPeriodOf(invoice))
        .thenReturn(new BilledPeriod(FAILED_PERIOD_START, FAILED_PERIOD_END));
  }

  @Test
  void a_failed_monthly_renewal_payment_requests_a_client_notification() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var invoice = givenFailedInvoice("subscription_cycle");
    givenResolvedPlan(invoice, BillingInterval.MONTHLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(
                SubscriptionPaymentFailureNotificationRequested.builder()
                    .userId(userId)
                    .stripeInvoiceId(FAILED_INVOICE_ID)
                    .planName("Pro")
                    .amountInCentsWithVat(12_000L)
                    .periodStartDatetime(Instant.ofEpochSecond(FAILED_PERIOD_START))
                    .periodEndDatetime(Instant.ofEpochSecond(FAILED_PERIOD_END))
                    .nextPaymentAttemptDatetime(Instant.ofEpochSecond(NEXT_PAYMENT_ATTEMPT))
                    .paymentUrl("https://pay.stripe.com/in_failed")
                    .build()));
  }

  @Test
  void a_failed_monthly_payment_falls_back_on_the_active_subscription_plan() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var invoice = givenFailedInvoice("subscription_cycle");
    when(subscriptionPaymentService.resolvePlanFromStripe(invoice)).thenReturn(null);
    when(subscriptionPaymentService.billedPeriodOf(invoice))
        .thenReturn(new BilledPeriod(null, null));
    when(userSubscriptionProductService.findActiveUserSubscriptionProduct(userId))
        .thenReturn(
            Optional.of(
                UserSubscriptionProduct.builder()
                    .billingInterval(BillingInterval.MONTHLY)
                    .subscriptionProduct(
                        SubscriptionProduct.builder().id("plan_id").name("Essentiel").build())
                    .build()));
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(
                SubscriptionPaymentFailureNotificationRequested.builder()
                    .userId(userId)
                    .stripeInvoiceId(FAILED_INVOICE_ID)
                    .planName("Essentiel")
                    .amountInCentsWithVat(12_000L)
                    .nextPaymentAttemptDatetime(Instant.ofEpochSecond(NEXT_PAYMENT_ATTEMPT))
                    .paymentUrl("https://pay.stripe.com/in_failed")
                    .build()));
  }

  @Test
  void a_failed_first_subscription_payment_is_not_notified() {
    var invoice = givenFailedInvoice("subscription_create");
    givenResolvedPlan(invoice, BillingInterval.MONTHLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
    verify(userRepository, never()).findByStripeCustomerId(any());
  }

  @Test
  void a_failed_yearly_renewal_payment_is_not_notified() {
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(randomUUID().toString()).build()));
    var invoice = givenFailedInvoice("subscription_cycle");
    givenResolvedPlan(invoice, BillingInterval.YEARLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void a_failed_payment_of_a_one_shot_invoice_is_not_notified() {
    var invoice = givenFailedInvoice("subscription_cycle");
    when(invoice.getSubscription()).thenReturn(null);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void a_failed_renewal_payment_of_an_unknown_customer_is_not_notified() {
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID)).thenReturn(Optional.empty());
    var invoice = givenFailedInvoice("subscription_cycle");
    givenResolvedPlan(invoice, BillingInterval.MONTHLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
  }

  @Test
  void a_retried_failed_monthly_renewal_payment_is_not_notified_again() {
    var invoice = givenFailedInvoice("subscription_cycle");
    when(invoice.getAttemptCount()).thenReturn(2L);
    givenResolvedPlan(invoice, BillingInterval.MONTHLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer, never()).accept(anyList());
    verify(userRepository, never()).findByStripeCustomerId(any());
  }

  @Test
  void a_failed_monthly_renewal_payment_without_known_attempt_count_is_notified() {
    var userId = randomUUID().toString();
    when(userRepository.findByStripeCustomerId(CUSTOMER_ID))
        .thenReturn(Optional.of(User.builder().id(userId).build()));
    var invoice = givenFailedInvoice("subscription_cycle");
    when(invoice.getAttemptCount()).thenReturn(null);
    givenResolvedPlan(invoice, BillingInterval.MONTHLY);
    var event = givenStripeObjectEvent("invoice.payment_failed", invoice);

    try (MockedStatic<Webhook> webhook = mockStatic(Webhook.class)) {
      webhook.when(() -> Webhook.constructEvent(PAYLOAD, SIGNATURE, SECRET)).thenReturn(event);

      subject.handleEvent(PAYLOAD, SIGNATURE);
    }

    verify(eventProducer)
        .accept(
            List.of(
                SubscriptionPaymentFailureNotificationRequested.builder()
                    .userId(userId)
                    .stripeInvoiceId(FAILED_INVOICE_ID)
                    .planName("Pro")
                    .amountInCentsWithVat(12_000L)
                    .periodStartDatetime(Instant.ofEpochSecond(FAILED_PERIOD_START))
                    .periodEndDatetime(Instant.ofEpochSecond(FAILED_PERIOD_END))
                    .nextPaymentAttemptDatetime(Instant.ofEpochSecond(NEXT_PAYMENT_ATTEMPT))
                    .paymentUrl("https://pay.stripe.com/in_failed")
                    .build()));
  }
}
