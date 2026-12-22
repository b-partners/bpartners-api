package app.bpartners.api.integration;

import static app.bpartners.api.integration.conf.utils.TestUtils.JANE_DOE_TOKEN;
import static app.bpartners.api.integration.conf.utils.TestUtils.JOE_DOE_TOKEN;
import static app.bpartners.api.integration.conf.utils.TestUtils.setUpCognito;
import static app.bpartners.api.integration.conf.utils.TestUtils.setUpLegalFileRepository;
import static app.bpartners.api.integration.conf.utils.TestUtils.setUpUserSubscription;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import app.bpartners.api.endpoint.event.model.AllAnalysisApiKeyCheckTriggered;
import app.bpartners.api.integration.conf.MockedThirdParties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@AutoConfigureMockMvc
class AnalysisApiKeyCheckTriggerIT extends MockedThirdParties {
  @BeforeEach
  void setUp() {
    setUpLegalFileRepository(legalFileRepositoryMock);
    setUpCognito(cognitoComponentMock);
    setUpUserSubscription(subscriptionService);
  }

  @Test
  void admin_triggers_the_check_of_all_analysis_api_keys() {
    var response = trigger(JOE_DOE_TOKEN);

    assertEquals(204, response.statusCode());
    verify(eventProducer).accept(List.of(new AllAnalysisApiKeyCheckTriggered()));
  }

  @Test
  void a_non_admin_user_cannot_trigger_the_check() {
    var response = trigger(JANE_DOE_TOKEN);

    assertEquals(403, response.statusCode());
    verifyNoInteractions(eventProducer);
  }

  @SneakyThrows
  private HttpResponse<String> trigger(String token) {
    var request =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + localPort + "/analysisApiKeyCheckTrigger"))
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
  }
}
