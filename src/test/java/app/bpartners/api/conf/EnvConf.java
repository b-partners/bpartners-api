package app.bpartners.api.conf;

import static app.bpartners.api.endpoint.event.AwsConf.TEST_ENV;
import static app.bpartners.api.integration.conf.utils.TestUtils.MOCK_SERVER_URL;

import app.bpartners.api.integration.conf.utils.TestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;

public class EnvConf {
  void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("server.port", TestUtils::findAvailableTcpPort);
    registry.add("sns.platform.arn", () -> "dummy");
    registry.add("admin.email", () -> "dummy");
    registry.add("aws.bucket.name", () -> "bpartners");
    registry.add("aws.s3.landing.bucket", () -> "landing");
    registry.add("aws.cognito.userPool.id", () -> "eu-west-3_vq2jlNjq7");
    registry.add("aws.cognito.userPool.domain", () -> "dummy");
    registry.add("aws.cognito.userPool.clientId", () -> "dummy");
    registry.add("aws.cognito.userPool.clientSecret", () -> "dummy");
    registry.add("aws.eventBridge.bus", () -> "dummy");
    registry.add("aws.sqs.mailboxUrl", () -> "dummy");
    registry.add("feature.detector.api.key", () -> "dummy");
    registry.add("feature.detector.application.name", () -> "dummy");
    registry.add("expressif.project.token", () -> "dummy");
    registry.add("ban.base.url", () -> "https://api-adresse.data.gouv.fr");
    registry.add("bridge.base.url", () -> "dummy");
    registry.add("bridge.version", () -> "dummy");
    registry.add("bridge.client.id", () -> "dummy");
    registry.add("bridge.client.secret", () -> "dummy");
    registry.add("google.calendar.apps.name", () -> "dummy");
    registry.add("google.calendar.client.id", () -> "dummy");
    registry.add("google.calendar.client.secret", () -> "dummy");
    registry.add("google.calendar.redirect.uris", () -> "https://dummy.com/success");
    registry.add("google.sheet.apps.name", () -> "dummy");
    registry.add("google.sheet.client.id", () -> "dummy");
    registry.add("google.sheet.client.secret", () -> "dummy");
    registry.add("google.sheet.redirect.uris", () -> "https://dummy.com/success");
    registry.add("spring.flyway.locations", () -> "classpath:/db/migration,classpath:/db/testdata");
    registry.add("env", () -> TEST_ENV);
    registry.add("geoserver.baseurl", () -> MOCK_SERVER_URL);
    registry.add("tile.extender.baseurl", () -> MOCK_SERVER_URL);
    registry.add("ign.geoserver.baseurl", () -> MOCK_SERVER_URL);
    registry.add("xyz.to.bbox.converter.url", () -> MOCK_SERVER_URL);
    registry.add("google.geocode.api.key", () -> "dummy");
    registry.add("stripe.subscription.product.essential.id", () -> "dummy");
    registry.add("stripe.subscription.product.basic.id", () -> "dummy");
    registry.add("dashboard.url", () -> "dummy");
    registry.add("google.captcha.secret", () -> "dummy");
    registry.add("google.captcha.url", () -> "https://google.com");
    registry.add("geo.jobs.admin.api.key", () -> "dummy");
    registry.add("geo.jobs.base.url", () -> "https://dum.my");
    registry.add("analysis.base.url", () -> "https://analysis.dum.my");
    registry.add("analysis.admin.api.key", () -> "dummy");
    registry.add("geodata.imagery.baseurl", () -> "https://dummy.com");
    registry.add("geodata.api.key", () -> "dummy");
    registry.add(
        "dashboard.token.signing.key", () -> "dummy-dashboard-token-signing-key-0123456789");
  }
}
