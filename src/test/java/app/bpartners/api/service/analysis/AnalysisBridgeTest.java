package app.bpartners.api.service.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.http.MediaType.IMAGE_PNG;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import app.bpartners.api.endpoint.rest.model.AnalysisCreateDetection;
import app.bpartners.api.endpoint.rest.model.AnalysisCreateRoofIntersections;
import app.bpartners.api.endpoint.rest.model.AnalysisDelimitationObjectType;
import app.bpartners.api.endpoint.rest.model.AnalysisDelimitationType;
import app.bpartners.api.endpoint.rest.model.AnalysisFeature;
import app.bpartners.api.endpoint.rest.model.AnalysisProspect;
import app.bpartners.api.endpoint.rest.model.AnalysisThreeDRequest;
import app.bpartners.api.service.bridge.DownstreamRelay;
import app.bpartners.api.service.geojobs.GeoJobsUserApiKey;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class AnalysisBridgeTest {
  private static final String ANALYSIS_BASE_URL = "http://analysis.local";
  private static final String USER_API_KEY = "user-analysis-key";
  private static final String DETECTION_JSON = "{\"id\":\"det-1\"}";
  private static final String THREE_D_JSON = "{\"id\":\"3d-1\"}";

  RestTemplate restTemplate = new RestTemplate();
  MockRestServiceServer geoJobs = MockRestServiceServer.bindTo(restTemplate).build();
  GeoJobsUserApiKey userApiKey = mock();
  AnalysisBridge subject =
      new AnalysisBridge(ANALYSIS_BASE_URL + "/", userApiKey, new DownstreamRelay(restTemplate));

  AnalysisBridgeTest() {
    when(userApiKey.ofAuthenticatedUser()).thenReturn(USER_API_KEY);
  }

  @Test
  void processDetection_posts_json_body_with_user_key() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(content().json("{\"emailReceiver\":\"a@b.c\",\"zoneName\":\"zone\"}"))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response =
        subject.processDetection(
            "det-1", new AnalysisCreateDetection().emailReceiver("a@b.c").zoneName("zone"));

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void processDetectionSynchronously_posts_json_body_with_user_key_and_encoded_id() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det%201/sync"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(header("Content-Type", "application/json"))
        .andExpect(content().json("{\"emailReceiver\":\"a@b.c\",\"zoneName\":\"zone\"}"))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response =
        subject.processDetectionSynchronously(
            "det 1", new AnalysisCreateDetection().emailReceiver("a@b.c").zoneName("zone"));

    assertEquals(DETECTION_JSON, response.getBody());
    assertEquals(APPLICATION_JSON, response.getHeaders().getContentType());
    geoJobs.verify();
  }

  @Test
  void processDetectionSynchronously_forwards_the_analysis_project() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/sync"))
        .andExpect(method(POST))
        .andExpect(
            content()
                .json(
                    "{\"emailReceiver\":\"a@b.c\",\"zoneName\":\"zone\","
                        + "\"projectKey\":\"session-1\",\"externalReference\":\"crm-42\"}"))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    subject.processDetectionSynchronously(
        "det-1",
        new AnalysisCreateDetection()
            .emailReceiver("a@b.c")
            .zoneName("zone")
            .projectKey("session-1")
            .externalReference("crm-42"));

    geoJobs.verify();
  }

  @Test
  void getDetection_gets_with_user_key() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response = subject.getDetection("det-1");

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void computeDetectionRoofsProperties_puts_with_user_key() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/roofs/properties"))
        .andExpect(method(PUT))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response = subject.computeDetectionRoofsProperties("det-1");

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void uploadDetectionImage_forwards_bytes_and_content_type() {
    var image = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF};
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/image"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(header("Content-Type", "image/png"))
        .andExpect(content().bytes(image))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response = subject.uploadDetectionImage("det-1", image, IMAGE_PNG);

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void uploadDetectionPdf_forwards_bytes_and_content_type() {
    var pdf = new byte[] {'%', 'P', 'D', 'F', 0, (byte) 0xFF};
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/pdf"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(header("Content-Type", "application/pdf"))
        .andExpect(content().bytes(pdf))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response = subject.uploadDetectionPdf("det-1", pdf, APPLICATION_PDF);

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void sendDetectionNotifications_posts_prospect_json_and_relays_accepted() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/notifications"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(
            content()
                .json(
                    "{\"email\":\"jane.doe@example.com\",\"firstName\":\"Jane\","
                        + "\"lastName\":\"Doe\",\"phone\":\"+33612345678\","
                        + "\"address\":\"12 rue de la Paix, 75002 Paris\"}"))
        .andRespond(withStatus(ACCEPTED));

    var response =
        subject.sendDetectionNotifications(
            "det-1",
            new AnalysisProspect()
                .email("jane.doe@example.com")
                .firstName("Jane")
                .lastName("Doe")
                .phone("+33612345678")
                .address("12 rue de la Paix, 75002 Paris"));

    assertEquals(ACCEPTED, response.getStatusCode());
    geoJobs.verify();
  }

  @Test
  void sendDetectionRooferEmail_posts_prospect_json() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/roofer/email"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(content().json("{\"email\":\"a@b.c\",\"firstName\":\"Jo\"}"))
        .andRespond(withSuccess(DETECTION_JSON, APPLICATION_JSON));

    var response =
        subject.sendDetectionRooferEmail(
            "det-1", new AnalysisProspect().email("a@b.c").firstName("Jo"));

    assertEquals(DETECTION_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void processThreeD_posts_request_json() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(
            content()
                .json(
                    "{\"delimitationObjectType\":\"BUILDING_ROOF\","
                        + "\"delimitationType\":\"USER_DEFINED_DELIMITATION\","
                        + "\"projectKey\":\"session-1\"}"))
        .andRespond(withSuccess(THREE_D_JSON, APPLICATION_JSON));

    var response =
        subject.processThreeD(
            "3d-1",
            new AnalysisThreeDRequest()
                .delimitationObjectType(AnalysisDelimitationObjectType.fromValue("BUILDING_ROOF"))
                .delimitationType(AnalysisDelimitationType.USER_DEFINED_DELIMITATION)
                .projectKey("session-1"));

    assertEquals(THREE_D_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void processThreeDSynchronously_posts_request_json() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1/sync"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(
            content()
                .json(
                    "{\"delimitationObjectType\":\"BUILDING_ROOF\","
                        + "\"delimitationType\":\"USER_DEFINED_DELIMITATION\"}"))
        .andRespond(withSuccess(THREE_D_JSON, APPLICATION_JSON));

    var response =
        subject.processThreeDSynchronously(
            "3d-1",
            new AnalysisThreeDRequest()
                .delimitationObjectType(AnalysisDelimitationObjectType.fromValue("BUILDING_ROOF"))
                .delimitationType(AnalysisDelimitationType.USER_DEFINED_DELIMITATION));

    assertEquals(THREE_D_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void processThreeDSynchronously_forwards_the_analysis_project() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1/sync"))
        .andExpect(method(POST))
        .andExpect(
            content()
                .json(
                    "{\"delimitationObjectType\":\"BUILDING_ROOF\","
                        + "\"delimitationType\":\"USER_DEFINED_DELIMITATION\","
                        + "\"projectKey\":\"session-1\",\"externalReference\":\"crm-42\"}"))
        .andRespond(withSuccess(THREE_D_JSON, APPLICATION_JSON));

    subject.processThreeDSynchronously(
        "3d-1",
        new AnalysisThreeDRequest()
            .delimitationObjectType(AnalysisDelimitationObjectType.fromValue("BUILDING_ROOF"))
            .delimitationType(AnalysisDelimitationType.USER_DEFINED_DELIMITATION)
            .projectKey("session-1")
            .externalReference("crm-42"));

    geoJobs.verify();
  }

  @Test
  void getThreeD_gets_with_user_key() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess(THREE_D_JSON, APPLICATION_JSON));

    var response = subject.getThreeD("3d-1");

    assertEquals(THREE_D_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void computeThreeDIntersections_puts_feature_json() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1/intersections"))
        .andExpect(method(PUT))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andExpect(content().json("{\"feature\":{\"type\":\"Feature\"}}"))
        .andRespond(withSuccess(THREE_D_JSON, APPLICATION_JSON));

    var response =
        subject.computeThreeDIntersections(
            "3d-1",
            new AnalysisCreateRoofIntersections()
                .feature(new AnalysisFeature().type(AnalysisFeature.TypeEnum.FEATURE)));

    assertEquals(THREE_D_JSON, response.getBody());
    geoJobs.verify();
  }

  @Test
  void getCoverage_forwards_given_params_exactly_as_received() {
    geoJobs
        .expect(
            requestTo(
                ANALYSIS_BASE_URL
                    + "/v1/roof-coverage?address=1%20rue%20de%20Paris&longitude=2.35&latitude=48.85"
                    + "&types=IMAGERY&types=LIDAR"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess("{\"imagery\":{}}", APPLICATION_JSON));

    var response =
        subject.getCoverage(
            "address=1%20rue%20de%20Paris&longitude=2.35&latitude=48.85"
                + "&types=IMAGERY&types=LIDAR");

    assertEquals("{\"imagery\":{}}", response.getBody());
    geoJobs.verify();
  }

  @Test
  void getCoverage_without_params_calls_bare_path() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/roof-coverage"))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    subject.getCoverage(null);

    geoJobs.verify();
  }

  @Test
  void getGeocode_forwards_position_and_skips_absent_address() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/geocode?longitude=2.35&latitude=48.85"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess("{\"type\":\"Feature\"}", APPLICATION_JSON));

    var response = subject.getGeocode("longitude=2.35&latitude=48.85");

    assertEquals("{\"type\":\"Feature\"}", response.getBody());
    geoJobs.verify();
  }

  @Test
  void getGeocode_forwards_an_encoded_address_unchanged() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/geocode?address=Tour%20Eiffel%2C%20Paris"))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    subject.getGeocode("address=Tour%20Eiffel%2C%20Paris");

    geoJobs.verify();
  }

  @Test
  void getGeocode_drops_unknown_params_and_the_callers_api_key() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/geocode?address=a"))
        .andExpect(header("x-api-key", USER_API_KEY))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    subject.getGeocode("x-api-key=caller&address=a&types=IMAGERY");

    geoJobs.verify();
  }

  @Test
  void getCoverage_forwards_plain_commas_and_plus_as_received() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/roof-coverage?address=Tour+Eiffel,+Paris"))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    subject.getCoverage("address=Tour+Eiffel,+Paris");

    geoJobs.verify();
  }

  @Test
  void geo_jobs_client_error_is_relayed_with_its_status_body_and_content_type() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1"))
        .andRespond(
            withStatus(FORBIDDEN)
                .body("{\"message\":\"forbidden\"}")
                .contentType(APPLICATION_JSON));

    var response = subject.getDetection("det-1");

    assertEquals(FORBIDDEN, response.getStatusCode());
    assertEquals("{\"message\":\"forbidden\"}", response.getBody());
    assertEquals(APPLICATION_JSON, response.getHeaders().getContentType());
  }

  @Test
  void geo_jobs_bad_request_on_post_is_relayed() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/detections/det-1/pdf"))
        .andRespond(
            withStatus(BAD_REQUEST).body("{\"message\":\"bad\"}").contentType(APPLICATION_JSON));

    var response = subject.uploadDetectionPdf("det-1", new byte[] {1}, APPLICATION_PDF);

    assertEquals(BAD_REQUEST, response.getStatusCode());
    assertEquals("{\"message\":\"bad\"}", response.getBody());
  }

  @Test
  void geo_jobs_server_error_without_content_type_is_relayed_without_content_type() {
    geoJobs
        .expect(requestTo(ANALYSIS_BASE_URL + "/v1/3d/3d-1"))
        .andRespond(withStatus(INTERNAL_SERVER_ERROR));

    var response = subject.getThreeD("3d-1");

    assertEquals(INTERNAL_SERVER_ERROR, response.getStatusCode());
    assertNull(response.getHeaders().getContentType());
  }
}
