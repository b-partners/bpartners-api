package app.bpartners.api.service.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class AnalysisMonitoringApiTest {
  private static final String BASE_URL = "http://analysis.local";

  RestTemplate restTemplate = new RestTemplate();
  MockRestServiceServer analysis = MockRestServiceServer.bindTo(restTemplate).build();
  RestTemplate projectRestTemplate = new RestTemplate();
  MockRestServiceServer projectAnalysis = MockRestServiceServer.bindTo(projectRestTemplate).build();
  AnalysisMonitoringApi subject =
      new AnalysisMonitoringApi(restTemplate, BASE_URL + "/", projectRestTemplate);

  @Test
  void the_detections_of_a_consumer_are_read_with_its_own_key() {
    var from = Instant.parse("2026-12-01T00:00:00Z");
    analysis
        .expect(
            requestTo(
                BASE_URL + "/v1/monitored-requests?from=2026-12-01T00:00:00Z&page=2&pageSize=10"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", "user-key"))
        .andRespond(
            withSuccess(
                "[{\"id\":\"d1\",\"consumerId\":\"c1\",\"type\":\"MODEL_3D\","
                    + "\"projectKey\":\"v1:abc\",\"externalReference\":null,"
                    + "\"address\":\"1 rue de Paris\",\"zone\":null,"
                    + "\"creationDatetime\":\"2026-12-02T10:00:00Z\"}]",
                APPLICATION_JSON));

    assertEquals(
        List.of(
            new MonitoredRequest(
                "d1",
                "c1",
                MonitoredRequest.Type.MODEL_3D,
                "v1:abc",
                null,
                "1 rue de Paris",
                null,
                Instant.parse("2026-12-02T10:00:00Z"))),
        subject.findAll("user-key", from, 2, 10));
    analysis.verify();
  }

  @Test
  void the_detections_of_a_project_are_read_filtered_by_project_key_and_external_reference() {
    projectAnalysis
        .expect(
            requestTo(
                BASE_URL
                    + "/v1/monitored-requests?projectKey=v1:abc&externalReference=ref%201"
                    + "&page=1&pageSize=500"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", "user-key"))
        .andRespond(withSuccess("[]", APPLICATION_JSON));

    assertEquals(List.of(), subject.findAllOfProject("user-key", "v1:abc", "ref 1"));
    projectAnalysis.verify();
  }

  @Test
  void the_null_or_blank_filters_of_a_project_are_ignored() {
    projectAnalysis
        .expect(
            requestTo(BASE_URL + "/v1/monitored-requests?projectKey=v1:abc&page=1&pageSize=500"))
        .andRespond(withSuccess("[]", APPLICATION_JSON));
    projectAnalysis
        .expect(
            requestTo(
                BASE_URL + "/v1/monitored-requests?externalReference=ref&page=1&pageSize=500"))
        .andRespond(withSuccess("[]", APPLICATION_JSON));

    subject.findAllOfProject("user-key", "v1:abc", null);
    subject.findAllOfProject("user-key", " ", "ref");
    projectAnalysis.verify();
  }
}
