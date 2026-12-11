package app.bpartners.api.endpoint.rest.controller;

import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.http.MediaType.IMAGE_PNG;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.bpartners.api.endpoint.rest.model.GeoJobsCreateRoofIntersections;
import app.bpartners.api.endpoint.rest.model.GeoJobsDelimitationObjectType;
import app.bpartners.api.endpoint.rest.model.GeoJobsDelimitationType;
import app.bpartners.api.endpoint.rest.model.GeoJobsThreeDRequest;
import app.bpartners.api.service.geojobs.GeoJobsBridge;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class GeoJobsControllerTest {
  private static final String RELAYED_JSON = "{\"id\":\"relayed\"}";

  GeoJobsBridge geoJobsBridge = mock();
  MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new GeoJobsController(geoJobsBridge)).build();

  @Test
  void get_detection_binds_id() throws Exception {
    when(geoJobsBridge.getDetection(any())).thenReturn(relayedJson());

    mockMvc
        .perform(get("/geo-jobs/detections/det-1"))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).getDetection("det-1");
  }

  @Test
  void put_detection_roofs_properties_binds_id() throws Exception {
    when(geoJobsBridge.computeDetectionRoofsProperties(any())).thenReturn(relayedJson());

    mockMvc
        .perform(put("/geo-jobs/detections/det-1/roofs/properties"))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).computeDetectionRoofsProperties("det-1");
  }

  @Test
  void post_detection_image_binds_bytes_and_content_type() throws Exception {
    var image = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xFF};
    when(geoJobsBridge.uploadDetectionImage(any(), any(), any())).thenReturn(relayedJson());

    mockMvc
        .perform(post("/geo-jobs/detections/det-1/image").contentType(IMAGE_PNG).content(image))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).uploadDetectionImage(eq("det-1"), aryEq(image), eq(IMAGE_PNG));
  }

  @Test
  void post_detection_pdf_binds_bytes_and_content_type() throws Exception {
    var pdf = new byte[] {'%', 'P', 'D', 'F', 0, (byte) 0xFF};
    when(geoJobsBridge.uploadDetectionPdf(any(), any(), any())).thenReturn(relayedJson());

    mockMvc
        .perform(post("/geo-jobs/detections/det-1/pdf").contentType(APPLICATION_PDF).content(pdf))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).uploadDetectionPdf(eq("det-1"), aryEq(pdf), eq(APPLICATION_PDF));
  }

  @Test
  void get_three_d_binds_id() throws Exception {
    when(geoJobsBridge.getThreeD(any())).thenReturn(relayedJson());

    mockMvc
        .perform(get("/geo-jobs/3d/3d-1"))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).getThreeD("3d-1");
  }

  @Test
  void put_three_d_intersections_binds_id_and_feature() throws Exception {
    when(geoJobsBridge.computeThreeDIntersections(any(), any())).thenReturn(relayedJson());

    mockMvc
        .perform(
            put("/geo-jobs/3d/3d-1/intersections")
                .contentType(APPLICATION_JSON)
                .content("{\"feature\":{\"type\":\"Feature\",\"properties\":{\"id\":\"f1\"}}}"))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge)
        .computeThreeDIntersections(
            eq("3d-1"),
            argThat(
                (GeoJobsCreateRoofIntersections intersections) ->
                    "f1".equals(intersections.getFeature().getProperties().getId())));
  }

  @Test
  void get_coverage_passes_the_raw_query_string_including_repeated_types() throws Exception {
    var rawQuery = "address=1%20rue%2C%20Paris&longitude=2.35&types=IMAGERY&types=LIDAR";
    when(geoJobsBridge.getCoverage(rawQuery)).thenReturn(relayedJson());

    mockMvc
        .perform(get(URI.create("/geo-jobs/coverage?" + rawQuery)))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).getCoverage(rawQuery);
  }

  @Test
  void get_coverage_and_geocode_relay_unparseable_params_instead_of_failing_binding()
      throws Exception {
    var rawQuery = "longitude=abc&latitude=12,5&types=NOPE";
    when(geoJobsBridge.getCoverage(rawQuery)).thenReturn(relayedJson());
    when(geoJobsBridge.getGeocode(rawQuery)).thenReturn(relayedJson());

    mockMvc.perform(get(URI.create("/geo-jobs/coverage?" + rawQuery))).andExpect(status().isOk());
    mockMvc.perform(get(URI.create("/geo-jobs/geocode?" + rawQuery))).andExpect(status().isOk());

    verify(geoJobsBridge).getCoverage(rawQuery);
    verify(geoJobsBridge).getGeocode(rawQuery);
  }

  @Test
  void get_geocode_passes_the_raw_query_string() throws Exception {
    var rawQuery = "address=Tour%20Eiffel%2C%20Paris&longitude=2.35&latitude=48.85";
    when(geoJobsBridge.getGeocode(rawQuery)).thenReturn(relayedJson());

    mockMvc
        .perform(get(URI.create("/geo-jobs/geocode?" + rawQuery)))
        .andExpect(status().isOk())
        .andExpect(content().string(RELAYED_JSON));

    verify(geoJobsBridge).getGeocode(rawQuery);
  }

  @Test
  void upstream_error_status_body_and_content_type_are_relayed() throws Exception {
    when(geoJobsBridge.getDetection(any()))
        .thenReturn(
            ResponseEntity.status(FORBIDDEN)
                .contentType(APPLICATION_JSON)
                .body("{\"message\":\"forbidden\"}"));

    mockMvc
        .perform(get("/geo-jobs/detections/det-1"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentType(APPLICATION_JSON_VALUE))
        .andExpect(content().string("{\"message\":\"forbidden\"}"));
  }

  private static ResponseEntity<String> relayedJson() {
    return ResponseEntity.ok().contentType(APPLICATION_JSON).body(RELAYED_JSON);
  }

  private static boolean isTheSentThreeDRequest(GeoJobsThreeDRequest request) {
    var feature = request.getDelimitations().get(0);
    return request.getDelimitationObjectType()
            == GeoJobsDelimitationObjectType.fromValue("BUILDING_ROOF")
        && request.getDelimitationType() == GeoJobsDelimitationType.USER_DEFINED_DELIMITATION
        && "Polygon".equals(feature.getGeometry().getType().getValue())
        && "f1".equals(feature.getProperties().getId())
        && feature.getProperties().getZoom() == 20;
  }
}
