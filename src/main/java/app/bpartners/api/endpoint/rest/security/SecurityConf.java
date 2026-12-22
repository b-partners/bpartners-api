package app.bpartners.api.endpoint.rest.security;

import static app.bpartners.api.endpoint.rest.security.model.Role.*;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.OPTIONS;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import app.bpartners.api.endpoint.rest.security.matcher.SelfAccountHolderMatcher;
import app.bpartners.api.endpoint.rest.security.matcher.SelfAccountMatcher;
import app.bpartners.api.endpoint.rest.security.matcher.SelfPrimaryUserMatcher;
import app.bpartners.api.endpoint.rest.security.matcher.SelfUserAccountMatcher;
import app.bpartners.api.endpoint.rest.security.matcher.SelfUserMatcher;
import app.bpartners.api.model.exception.ForbiddenException;
import app.bpartners.api.service.subscription.PrimaryUserResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
@Slf4j
@EnableWebSecurity
public class SecurityConf {

  public static final String AUTHORIZATION_HEADER = "Authorization";
  private static final String ACCOUNT_AREA_PICTURE_PATH = "/accounts/*/areaPictures/*";
  private static final String ACCOUNT_AREA_PICTURE_ANNOTATION_PATH =
      "/accounts/*/areaPictures/*/annotations/*";
  private static final String ACCOUNT_RAW_FILE_PATH = "/accounts/*/files/*/raw";
  private static final String USER_ANALYSIS_PROJECT_PATH = "/users/*/analysisProjects/*";
  private final AuthProvider authProvider;
  private final HandlerExceptionResolver exceptionResolver;
  private final AuthenticatedResourceProvider authResourceProvider;
  private final PrimaryUserResolver primaryUserResolver;

  public SecurityConf(
      AuthProvider authProvider,
      // InternalToExternalErrorHandler behind
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
      AuthenticatedResourceProvider authResourceProvider,
      PrimaryUserResolver primaryUserResolver) {
    this.primaryUserResolver = primaryUserResolver;
    this.authProvider = authProvider;
    this.exceptionResolver = exceptionResolver;
    this.authResourceProvider = authResourceProvider;
  }

  @Bean
  public SecurityFilterChain configure(HttpSecurity http) throws Exception {
    // @formatter:off
    http.exceptionHandling(
            (exceptionHandler) ->
                exceptionHandler
                    .authenticationEntryPoint(
                        // note(spring-exception)
                        // https://stackoverflow.com/questions/59417122/how-to-handle-usernamenotfoundexception-spring-security
                        // issues like when a user tries to access a resource
                        // without appropriate authentication elements
                        (req, res, e) -> handleAccessFailure(req, res, e))
                    .accessDeniedHandler(
                        // note(spring-exception): issues like when a user not having required roles
                        (req, res, e) -> handleAccessFailure(req, res, e)))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // authenticate
        .authenticationProvider(authProvider)
        .addFilterBefore(
            bearerFilter(
                new NegatedRequestMatcher(
                    new OrRequestMatcher(
                        new AntPathRequestMatcher("/ping"),
                        new AntPathRequestMatcher("/preUsers", POST.name()),
                        new AntPathRequestMatcher("/onboarding"),
                        new AntPathRequestMatcher("/promoCodes/*", GET.name()),
                        new AntPathRequestMatcher("/sendEmail", POST.name()),
                        new AntPathRequestMatcher("/whoami", GET.name()),
                        new AntPathRequestMatcher("/users/*", GET.name()),
                        new AntPathRequestMatcher("/dummy-user", DELETE.name()),
                        new AntPathRequestMatcher("/onboardingInitiation", POST.name()),
                        new AntPathRequestMatcher("/users/*/legalFiles", GET.name()),
                        new AntPathRequestMatcher("/users/*/legalFiles/*", PUT.name()),
                        new AntPathRequestMatcher("/users/*/billingPortal", POST.name()),
                        new AntPathRequestMatcher("/users/*/paymentMethods", POST.name()),
                        new AntPathRequestMatcher("/users/*/subscriptionInitiation", POST.name()),
                        new AntPathRequestMatcher("/users/*/subscriptionTrial", POST.name()),
                        new AntPathRequestMatcher("/webhooks/stripe", POST.name()),
                        new AntPathRequestMatcher("/subscriptionPlans", GET.name()),
                        new AntPathRequestMatcher("/subscriptionBillingStats/signin"),
                        new AntPathRequestMatcher("/subscriptionBillingStats/logout", GET.name()),
                        new AntPathRequestMatcher("/**", OPTIONS.toString()),
                        new AntPathRequestMatcher("/whois/*", GET.name()),
                        new AntPathRequestMatcher("/health/db", GET.name()),
                        new AntPathRequestMatcher("/health/bucket", GET.name()),
                        new AntPathRequestMatcher("/health/email", GET.name()),
                        new AntPathRequestMatcher("/health/event1", GET.name()),
                        new AntPathRequestMatcher("/health/event2", GET.name()),
                        new AntPathRequestMatcher("/health/event/uuids", POST.name()),
                        new AntPathRequestMatcher("/captcha/token", GET.name()),
                        new AntPathRequestMatcher("/token/validate", POST.name())))),
            AnonymousAuthenticationFilter.class)
        .addFilterAfter(
            new ApiBridgeScopeFilter(apiBridgeEndpoints()), ExceptionTranslationFilter.class)
        // authorize
        .authorizeHttpRequests(
            (authorize) ->
                authorize
                    .requestMatchers("/ping")
                    .permitAll()
                    .requestMatchers(GET, "/whoami")
                    .permitAll()
                    .requestMatchers("/onboarding")
                    .permitAll()
                    .requestMatchers(GET, "/promoCodes/*")
                    .permitAll()
                    .requestMatchers("/sendEmail")
                    .permitAll()
                    .requestMatchers(GET, "/users/*")
                    .permitAll()
                    .requestMatchers("/onboardingInitiation")
                    .permitAll()
                    .requestMatchers(POST, "/preUsers")
                    .permitAll()
                    // Authentication check done in controller for legalFiles
                    .requestMatchers(GET, "/users/*/legalFiles")
                    .permitAll()
                    .requestMatchers(PUT, "/users/*/legalFiles/*")
                    .permitAll()
                    .requestMatchers(POST, "/users/*/billingPortal")
                    .permitAll()
                    .requestMatchers(POST, "/users/*/paymentMethods")
                    .permitAll()
                    // Authentication check done in user controller for subscription status
                    .requestMatchers(POST, "/users/*/subscriptionInitiation")
                    .permitAll()
                    // Authentication check done in user controller for the free trial
                    .requestMatchers(POST, "/users/*/subscriptionTrial")
                    .permitAll()
                    .requestMatchers(POST, "/webhooks/stripe")
                    .permitAll()
                    .requestMatchers(GET, "/subscriptionPlans")
                    .permitAll()
                    .requestMatchers(OPTIONS, "/**")
                    .permitAll()
                    .requestMatchers(GET, "/whois/*")
                    .permitAll()
                    .requestMatchers(GET, "/health/db")
                    .permitAll()
                    .requestMatchers(GET, "/health/bucket")
                    .permitAll()
                    .requestMatchers(GET, "/health/event1")
                    .permitAll()
                    .requestMatchers(GET, "/health/event2")
                    .permitAll()
                    .requestMatchers(POST, "/health/event/uuids")
                    .permitAll()
                    .requestMatchers(GET, "/health/email")
                    .permitAll()
                    .requestMatchers(DELETE, "/dummy-user")
                    .permitAll()
                    .requestMatchers(GET, "/captcha/token")
                    .permitAll()
                    .requestMatchers(POST, "/token/validate")
                    .permitAll()
                    .requestMatchers(GET, "/api/keys")
                    .authenticated()
                    .requestMatchers(DELETE, "/api/keys")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(DELETE, "/prospect/*")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/accountHolders")
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(GET, "/users")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/promoCodes")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/promoCodes/*/users")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/users/subscriptionRegistration")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/landing-file/*")
                    .authenticated()
                    .requestMatchers(GET, "/landing-file/*")
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/subscriptionConsumptionLogs", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/subscriptionUpgrade",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/subscriptionTrialEligibility",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/paymentMethods",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            PUT,
                            "/users/*/paymentMethods",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/subscriptionCommitments",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            POST,
                            "/users/*/subscriptionCommitments",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            POST,
                            "/users/*/subscriptionCommitments/*/autoRenewalStatus",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(POST, "/users/*/keys")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/users/*/keys")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(
                        new SelfUserMatcher(DELETE, "/users/*/keys", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/subscriptionConsumptionLogs", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            POST,
                            "/users/*/subscriptionUpgrade",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            PUT,
                            "/users/*/subscriptionUpgrades/*",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/subordinatesUsers", authResourceProvider))
                    .authenticated()
                    .requestMatchers(POST, "/invoicesRefresh")
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/customers", authResourceProvider))
                    .authenticated()
                    .requestMatchers(POST, "/invoicesRefresh")
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(POST, "/subscriptions/stripeBackfill")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/monthlySubscriptionInvoiceTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/monthlySubscriptionCreditGrantTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/transitionalSubscriptionCreditGrantTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/immediateSubscriptionCancellationTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/subscriptionTerminationTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/subscriptionCalendarAlignmentTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/analysisApiKeyCheckTrigger")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/monthlyUpcomingDebitedCustomers/*/*")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/users/defaultPaymentMethodBackfill")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(POST, "/creditPurchases/invoiceBackfill")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/subscriptionBillingStats/signin")
                    .permitAll()
                    .requestMatchers(POST, "/subscriptionBillingStats/signin")
                    .permitAll()
                    .requestMatchers(GET, "/subscriptionBillingStats/logout")
                    .permitAll()
                    .requestMatchers(GET, "/subscriptionBillingStats")
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(GET, "/subscriptionInvoices/export")
                    .hasAnyRole(SUBSCRIPTION_INVOICE_EXPORTER.getRole(), ADMIN_ROLE.getRole())
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/customers/export", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(POST, "/accounts/*/customers", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(PUT, "/accounts/*/customers", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/customers/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/customers/upload", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/{id}/customers/status", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/transactions", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/transactions/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/transactions/exportLink", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/transactions/*/invoices/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/transactions/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/transactions/exportLink", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/transactions/*/invoices/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET,
                            "/accounts/*/transactions/*/supportingDocuments",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST,
                            "/accounts/*/transactions/*/supportingDocuments",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            DELETE,
                            "/accounts/*/transactions/*/supportingDocuments",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, "/users/*/accounts", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            POST,
                            "/users/*/subscriptionCancel",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/deviceRegistration", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserAccountMatcher(
                            GET, "/users/*/accounts/*/accountHolders", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET,
                            "/accountHolders/*/prospects/evaluationJobs/*",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserAccountMatcher(
                            POST,
                            "/users/*/accounts/*/initiateAccountValidation",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserAccountMatcher(
                            PUT, "/users/*/accounts/*/identity", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserAccountMatcher(
                            POST, "/users/*/accounts/*/active", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserAccountMatcher(
                            POST,
                            "/users/*/accounts/*/initiateBankConnection",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/initiateBankConnection", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(POST, "/users/*/disconnectBank", authResourceProvider))
                    .authenticated()
                    .requestMatchers(GET, "/accounts/*/invoices/exportLink")
                    .hasAnyRole(INVOICE_RELAUNCHER.getRole(), EVAL_PROSPECT.getRole())
                    .requestMatchers(GET, "/users/*/invoiceExportRequests/*")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/invoiceExportRequests")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/invoiceExportRequests")
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/subscriptionInvoices",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/subscriptionInvoiceSummaries",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/invoices/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(PUT, "/accounts/*/invoices/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/invoices/archive", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/products", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/products/export", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/products/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(PUT, "/accounts/*/products", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(POST, "/accounts/*/products", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/products/upload", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/{aId}/products/status", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/invoices", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/paymentInitiations", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/transactionCategories", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST,
                            "/accounts/*/transactions/*/transactionCategories",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, "/accounts/*/files/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(GET, "/areaPictureMapLayers")
                    .authenticated()
                    .requestMatchers(GET, "/map/layers")
                    .authenticated()
                    .requestMatchers(GET, "/map/layers/actual")
                    .authenticated()
                    .requestMatchers(GET, "/geodata/geocode")
                    .authenticated()
                    .requestMatchers(PUT, "/geodata/lidar/caching/*")
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/areaPictures", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, ACCOUNT_AREA_PICTURE_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, ACCOUNT_AREA_PICTURE_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/areaPictures/*/annotations", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET,
                            "/accounts/*/areaPictures/*/annotations/drafts",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/annotations/drafts", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/annotations/exports", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/annotations/convert", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/annotations/lon-lat/convert", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, ACCOUNT_AREA_PICTURE_ANNOTATION_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, ACCOUNT_AREA_PICTURE_ANNOTATION_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(POST, ACCOUNT_RAW_FILE_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/files/*/multipart", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(GET, ACCOUNT_RAW_FILE_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/marketplaces", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/transactionsSummary", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/invoicesSummary", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/invoiceRelaunchConf", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/invoiceRelaunchConf", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/invoices/statuses", authResourceProvider))
                    .hasAnyRole(ADMIN_ROLE.getRole())
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/invoices/*/relaunches", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/invoices/*/relaunch", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/invoices/relaunches", authResourceProvider))
                    .hasAnyRole(INVOICE_RELAUNCHER.getRole())
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/invoices/*/relaunchConf", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT, "/accounts/*/invoices/*/relaunchConf", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            POST, "/accounts/*/invoices/*/duplication", authResourceProvider))
                    .authenticated()
                    .requestMatchers(GET, "/businessActivities")
                    .authenticated()
                    // TODO: set SelfUserAccountHolderMatcher
                    .requestMatchers(PUT, "/users/*/accounts/*/accountHolders/*/businessActivities")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/accounts/*/accountHolders/*/revenueTargets")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/accounts/*/accountHolders/*/companyInfo")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/accounts/*/accountHolders/*/globalInfo")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/accountHolders/*/feedback/*")
                    .authenticated()
                    .requestMatchers(POST, "/users/*/accountHolders/*/feedback")
                    .authenticated()
                    .requestMatchers(GET, "/users/*/accountHolders/*/emailRecipients")
                    .authenticated()
                    .requestMatchers(PUT, "/users/*/accountHolders/*/emailRecipients")
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            GET, "/accounts/*/paymentRequests", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET, "/accountHolders/*/prospects", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET,
                            "/accountHolders/*/prospects/evaluationJobs",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            PUT,
                            "/accountHolders/*/prospects/evaluationJobs",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            PUT,
                            "/accountHolders/*/prospects/*/prospectConversion",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            PUT, "/accountHolders/*/prospects", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST,
                            "/accountHolders/*/prospects/*/notifications",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST,
                            "/accountHolders/*/prospects/*/notifications/attachmentUploads",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST, "/accountHolders/*/prospects", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST,
                            "/accountHolders/*/prospects/prospectsEvaluation",
                            authResourceProvider))
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST, "/accountHolders/*/prospects/evaluations", authResourceProvider))
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST, "/accountHolders/*/prospects/import", authResourceProvider))
                    .hasAnyRole(EVAL_PROSPECT.getRole())
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            PUT, "/accountHolders/*/prospects/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET, "/accountHolders/*/prospects/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            POST, "/accountHolders/*/prospects/*/analyses", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET, "/accountHolders/*/prospects/*/analyses", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            GET, "/accountHolders/*/prospects/*/analyses/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountHolderMatcher(
                            PUT, "/accountHolders/*/prospects/*/analyses/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(POST, "/prospectsRelaunch")
                    .hasAnyRole(INVOICE_RELAUNCHER.getRole()) // TODO: add PROSPECT_RELAUNCHER
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/calendars/*/events", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            PUT, "/users/*/calendars/*/events", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/calendars/oauth2/consent", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, "/users/*/calendars", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/calendars/oauth2/auth", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/sheets/oauth2/consent", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/sheets/oauth2/auth", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfAccountMatcher(
                            PUT,
                            "/accounts/*/invoices/{iId}/paymentRegulations/*/paymentMethod",
                            authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(PUT, "/users/*/emails", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, "/users/*/emails", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            POST, "/users/*/detectionTracking", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/detectionTracking", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, "/users/*/analysisProjects", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, USER_ANALYSIS_PROJECT_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(PUT, USER_ANALYSIS_PROJECT_PATH, authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            PUT, "/users/*/analysisProjects/*/2d", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            PUT, "/users/*/analysisProjects/*/3d", authResourceProvider))
                    .authenticated()
                    .requestMatchers(POST, "/address/autocomplete")
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/secondaryUsers",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            POST,
                            "/users/*/secondaryUsers",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            DELETE,
                            "/users/*/secondaryUsers/*",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/secondaryUserInvitations", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            PUT, "/users/*/secondaryUserInvitations/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(GET, "/creditPacks")
                    .authenticated()
                    .requestMatchers(GET, "/creditPacks/*")
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(GET, "/users/*/creditBalance", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            GET,
                            "/users/*/creditPurchases",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfPrimaryUserMatcher(
                            PUT,
                            "/users/*/creditPurchases/*",
                            authResourceProvider,
                            primaryUserResolver))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/creditTransactions", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        new SelfUserMatcher(
                            GET, "/users/*/creditTransactions/*", authResourceProvider))
                    .authenticated()
                    .requestMatchers(
                        POST, "/geo-jobs/detections/*/sync", "/analysis/detections/*/sync")
                    .authenticated()
                    .requestMatchers(POST, "/geo-jobs/detections/*", "/analysis/detections/*")
                    .authenticated()
                    .requestMatchers(
                        POST,
                        "/geo-jobs/detections/*/notifications",
                        "/analysis/detections/*/notifications")
                    .authenticated()
                    .requestMatchers(GET, "/geo-jobs/detections/*", "/analysis/detections/*")
                    .authenticated()
                    .requestMatchers(
                        PUT,
                        "/geo-jobs/detections/*/roofs/properties",
                        "/analysis/detections/*/roofs/properties")
                    .authenticated()
                    .requestMatchers(
                        POST, "/geo-jobs/detections/*/image", "/analysis/detections/*/image")
                    .authenticated()
                    .requestMatchers(
                        POST, "/geo-jobs/detections/*/pdf", "/analysis/detections/*/pdf")
                    .authenticated()
                    .requestMatchers(
                        POST,
                        "/geo-jobs/detections/*/roofer/email",
                        "/analysis/detections/*/roofer/email")
                    .authenticated()
                    .requestMatchers(POST, "/geo-jobs/3d/*/sync", "/analysis/3d/*/sync")
                    .authenticated()
                    .requestMatchers(POST, "/geo-jobs/3d/*", "/analysis/3d/*")
                    .authenticated()
                    .requestMatchers(GET, "/geo-jobs/3d/*", "/analysis/3d/*")
                    .authenticated()
                    .requestMatchers(
                        PUT, "/geo-jobs/3d/*/intersections", "/analysis/3d/*/intersections")
                    .authenticated()
                    .requestMatchers(GET, "/geo-jobs/coverage", "/analysis/coverage")
                    .authenticated()
                    .requestMatchers(GET, "/geo-jobs/geocode", "/analysis/geocode")
                    .authenticated()
                    .requestMatchers("/llm/toiture")
                    .authenticated()
                    .requestMatchers("/geoserver/wms")
                    .authenticated()
                    .requestMatchers(POST, "/token")
                    .authenticated()
                    .requestMatchers("/**")
                    .denyAll())

        // disable superfluous protections
        // Eg if all clients are non-browser then no csrf
        // https://docs.spring.io/spring-security/site/docs/3.2.0.CI-SNAPSHOT/reference/html/csrf.html,
        // Sec 13.3
        .csrf(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable);
    // formatter:on
    return http.build();
  }

  static RequestMatcher apiBridgeEndpoints() {
    return new OrRequestMatcher(
        new AntPathRequestMatcher("/llm/toiture"),
        new AntPathRequestMatcher("/map/layers", GET.name()),
        new AntPathRequestMatcher("/map/layers/actual", GET.name()),
        new AntPathRequestMatcher("/geodata/geocode", GET.name()),
        new AntPathRequestMatcher("/geodata/lidar/caching/*", PUT.name()),
        new AntPathRequestMatcher("/geoserver/wms"),
        new AntPathRequestMatcher("/geo-jobs/detections/*/sync", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*/sync", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*/notifications", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*/notifications", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*", GET.name()),
        new AntPathRequestMatcher("/analysis/detections/*", GET.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*/roofs/properties", PUT.name()),
        new AntPathRequestMatcher("/analysis/detections/*/roofs/properties", PUT.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*/image", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*/image", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*/pdf", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*/pdf", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/detections/*/roofer/email", POST.name()),
        new AntPathRequestMatcher("/analysis/detections/*/roofer/email", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/3d/*/sync", POST.name()),
        new AntPathRequestMatcher("/analysis/3d/*/sync", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/3d/*", POST.name()),
        new AntPathRequestMatcher("/analysis/3d/*", POST.name()),
        new AntPathRequestMatcher("/geo-jobs/3d/*", GET.name()),
        new AntPathRequestMatcher("/analysis/3d/*", GET.name()),
        new AntPathRequestMatcher("/geo-jobs/3d/*/intersections", PUT.name()),
        new AntPathRequestMatcher("/analysis/3d/*/intersections", PUT.name()),
        new AntPathRequestMatcher("/geo-jobs/coverage", GET.name()),
        new AntPathRequestMatcher("/analysis/coverage", GET.name()),
        new AntPathRequestMatcher("/geo-jobs/geocode", GET.name()),
        new AntPathRequestMatcher("/analysis/geocode", GET.name()),
        // records read and written by the roof-analyser library
        new AntPathRequestMatcher("/users/*/accounts", GET.name()),
        new AntPathRequestMatcher("/users/*/accounts/*/accountHolders", GET.name()),
        new AntPathRequestMatcher(USER_ANALYSIS_PROJECT_PATH, PUT.name()),
        new AntPathRequestMatcher("/address/autocomplete", POST.name()),
        new AntPathRequestMatcher("/accountHolders/*/prospects", PUT.name()),
        new AntPathRequestMatcher("/accountHolders/*/prospects/*/notifications", POST.name()),
        new AntPathRequestMatcher(
            "/accountHolders/*/prospects/*/notifications/attachmentUploads", POST.name()),
        new AntPathRequestMatcher(ACCOUNT_RAW_FILE_PATH, GET.name()),
        new AntPathRequestMatcher(ACCOUNT_RAW_FILE_PATH, POST.name()),
        new AntPathRequestMatcher(ACCOUNT_AREA_PICTURE_PATH, GET.name()),
        new AntPathRequestMatcher(ACCOUNT_AREA_PICTURE_PATH, PUT.name()),
        new AntPathRequestMatcher("/accounts/*/areaPictures/*/annotations/drafts", GET.name()),
        new AntPathRequestMatcher(ACCOUNT_AREA_PICTURE_ANNOTATION_PATH, GET.name()),
        new AntPathRequestMatcher(ACCOUNT_AREA_PICTURE_ANNOTATION_PATH, PUT.name()),
        new AntPathRequestMatcher("/accounts/*/annotations/exports", POST.name()));
  }

  private Exception forbiddenWithRemoteInfo(Exception e, HttpServletRequest req) {
    log.info(
        String.format(
            "Access is denied for remote caller: address=%s, host=%s, port=%s",
            req.getRemoteAddr(), req.getRemoteHost(), req.getRemotePort()));
    return new ForbiddenException(e.getMessage());
  }

  private void handleAccessFailure(HttpServletRequest req, HttpServletResponse res, Exception e)
      throws IOException {
    if (isBillingStatsHtmlPage(req)) {
      res.sendRedirect("/subscriptionBillingStats/signin");
      return;
    }
    exceptionResolver.resolveException(req, res, null, forbiddenWithRemoteInfo(e, req));
  }

  private static boolean isBillingStatsHtmlPage(HttpServletRequest req) {
    var accept = req.getHeader("Accept");
    return GET.name().equalsIgnoreCase(req.getMethod())
        && "/subscriptionBillingStats".equals(req.getServletPath())
        && accept != null
        && accept.contains("text/html");
  }

  @Bean
  public AuthenticationManager authenticationManager() {
    return new ProviderManager(authProvider);
  }

  private BearerAuthFilter bearerFilter(RequestMatcher requestMatcher) {
    BearerAuthFilter bearerFilter = new BearerAuthFilter(requestMatcher, AUTHORIZATION_HEADER);
    bearerFilter.setAuthenticationManager(authenticationManager());
    bearerFilter.setAuthenticationSuccessHandler(
        (httpServletRequest, httpServletResponse, authentication) -> {});
    bearerFilter.setAuthenticationFailureHandler(
        // note(spring-exception)
        // issues like when a user is not found(i.e. UsernameNotFoundException)
        // or other exceptions thrown inside authentication provider.
        // In fact, this handles other authentication exceptions that are
        // not handled by AccessDeniedException and AuthenticationEntryPoint
        (req, res, e) -> handleAccessFailure(req, res, e));
    return bearerFilter;
  }
}
