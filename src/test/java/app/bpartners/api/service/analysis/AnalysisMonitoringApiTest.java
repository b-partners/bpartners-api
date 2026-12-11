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
  AnalysisMonitoringApi subject =
      new AnalysisMonitoringApi(restTemplate, BASE_URL + "/", "admin-key");

  @Test
  void the_requests_of_an_api_key_are_read_with_the_admin_key() {
    var from = Instant.parse("2026-12-01T00:00:00Z");
    analysis
        .expect(
            requestTo(
                BASE_URL
                    + "/v1/monitored-requests?apiKeyHash=hash&from=2026-12-01T00:00:00Z&page=2&pageSize=10"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", "admin-key"))
        .andRespond(
            withSuccess(
                "[{\"id\":\"r1\",\"method\":\"PUT\",\"path\":\"/v1/3d/t1/intersections\","
                    + "\"status\":200,\"requestDatetime\":\"2026-12-02T10:00:00Z\"}]",
                APPLICATION_JSON));

    assertEquals(
        List.of(
            new MonitoredRequest(
                "PUT", "/v1/3d/t1/intersections", 200, Instant.parse("2026-12-02T10:00:00Z"))),
        subject.findAllByApiKeyHash("hash", from, 2, 10));
    analysis.verify();
  }

  @Test
  void only_the_2xx_requests_are_successful() {
    var datetime = Instant.now();
    assertEquals(true, new MonitoredRequest("GET", "/p", 204, datetime).isSuccessful());
    assertEquals(false, new MonitoredRequest("GET", "/p", 404, datetime).isSuccessful());
    assertEquals(false, new MonitoredRequest("GET", "/p", 502, datetime).isSuccessful());
  }
}
