package app.bpartners.api.service.analysis;

import static app.bpartners.api.service.utils.SecurityUtils.API_KEY_HEADER;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.MediaType.APPLICATION_JSON;

import app.bpartners.api.endpoint.rest.model.AnalysisCreateDetection;
import app.bpartners.api.endpoint.rest.model.AnalysisCreateRoofIntersections;
import app.bpartners.api.endpoint.rest.model.AnalysisProspect;
import app.bpartners.api.endpoint.rest.model.AnalysisThreeDRequest;
import app.bpartners.api.service.bridge.DownstreamRelay;
import app.bpartners.api.service.bridge.ForwardedQuery;
import app.bpartners.api.service.geojobs.GeoJobsUserApiKey;
import java.net.URI;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

/** Relays the geo-jobs calls of the dashboard through the analysis API, which monitors them. */
@Component
public class AnalysisBridge {
  private static final String V1 = "v1";
  private static final String DETECTIONS = "detections";
  private static final String THREE_D = "3d";
  private static final Set<String> COVERAGE_PARAMS =
      Set.of("address", "longitude", "latitude", "types");
  private static final Set<String> GEOCODE_PARAMS = Set.of("address", "longitude", "latitude");

  private final String analysisBaseUrl;
  private final GeoJobsUserApiKey userApiKey;
  private final DownstreamRelay downstreamRelay;

  public AnalysisBridge(
      @Value("${analysis.base.url}") String analysisBaseUrl,
      GeoJobsUserApiKey userApiKey,
      DownstreamRelay downstreamRelay) {
    this.analysisBaseUrl = StringUtils.trimTrailingCharacter(analysisBaseUrl, '/');
    this.userApiKey = userApiKey;
    this.downstreamRelay = downstreamRelay;
  }

  public ResponseEntity<String> processDetection(
      String detectionId, AnalysisCreateDetection detection) {
    return callGeoJobs(POST, uriOf(DETECTIONS, detectionId), jsonRequest(detection));
  }

  public ResponseEntity<String> processDetectionSynchronously(
      String detectionId, AnalysisCreateDetection detection) {
    return callGeoJobs(POST, uriOf(DETECTIONS, detectionId, "sync"), jsonRequest(detection));
  }

  public ResponseEntity<String> getDetection(String detectionId) {
    return callGeoJobs(GET, uriOf(DETECTIONS, detectionId), bodylessRequest());
  }

  public ResponseEntity<String> computeDetectionRoofsProperties(String detectionId) {
    return callGeoJobs(
        PUT, uriOf(DETECTIONS, detectionId, "roofs", "properties"), bodylessRequest());
  }

  public ResponseEntity<String> uploadDetectionImage(
      String detectionId, byte[] image, MediaType imageType) {
    return callGeoJobs(POST, uriOf(DETECTIONS, detectionId, "image"), rawRequest(image, imageType));
  }

  public ResponseEntity<String> uploadDetectionPdf(
      String detectionId, byte[] pdf, MediaType pdfType) {
    return callGeoJobs(POST, uriOf(DETECTIONS, detectionId, "pdf"), rawRequest(pdf, pdfType));
  }

  public ResponseEntity<String> sendDetectionNotifications(
      String detectionId, AnalysisProspect prospect) {
    return callGeoJobs(
        POST, uriOf(DETECTIONS, detectionId, "notifications"), jsonRequest(prospect));
  }

  public ResponseEntity<String> sendDetectionRooferEmail(
      String detectionId, AnalysisProspect prospect) {
    return callGeoJobs(
        POST, uriOf(DETECTIONS, detectionId, "roofer", "email"), jsonRequest(prospect));
  }

  public ResponseEntity<String> processThreeD(
      String threeDId, AnalysisThreeDRequest threeDRequest) {
    return callGeoJobs(POST, uriOf(THREE_D, threeDId), jsonRequest(threeDRequest));
  }

  public ResponseEntity<String> processThreeDSynchronously(
      String threeDId, AnalysisThreeDRequest threeDRequest) {
    return callGeoJobs(POST, uriOf(THREE_D, threeDId, "sync"), jsonRequest(threeDRequest));
  }

  public ResponseEntity<String> getThreeD(String threeDId) {
    return callGeoJobs(GET, uriOf(THREE_D, threeDId), bodylessRequest());
  }

  public ResponseEntity<String> computeThreeDIntersections(
      String threeDId, AnalysisCreateRoofIntersections roofIntersections) {
    return callGeoJobs(
        PUT, uriOf(THREE_D, threeDId, "intersections"), jsonRequest(roofIntersections));
  }

  public ResponseEntity<String> getCoverage(String rawQuery) {
    return callGeoJobs(
        GET, queryUriOf("roof-coverage", rawQuery, COVERAGE_PARAMS), bodylessRequest());
  }

  public ResponseEntity<String> getGeocode(String rawQuery) {
    return callGeoJobs(GET, queryUriOf("geocode", rawQuery, GEOCODE_PARAMS), bodylessRequest());
  }

  private ResponseEntity<String> callGeoJobs(HttpMethod method, URI uri, HttpEntity<?> request) {
    return downstreamRelay.exchange(uri, method, request, String.class);
  }

  private URI queryUriOf(String pathSegment, String rawQuery, Set<String> allowedParams) {
    return pathBuilderOf(pathSegment)
        .query(ForwardedQuery.keeping(rawQuery, allowedParams))
        .build(true)
        .toUri();
  }

  private URI uriOf(String... pathSegments) {
    return pathBuilderOf(pathSegments).encode().build().toUri();
  }

  private UriComponentsBuilder pathBuilderOf(String... pathSegments) {
    return UriComponentsBuilder.fromUriString(analysisBaseUrl)
        .pathSegment(V1)
        .pathSegment(pathSegments);
  }

  private HttpEntity<Void> bodylessRequest() {
    return new HttpEntity<>(callerKeyHeaders());
  }

  private HttpEntity<Object> jsonRequest(Object body) {
    return rawRequest(body, APPLICATION_JSON);
  }

  private <T> HttpEntity<T> rawRequest(T body, MediaType contentType) {
    var headers = callerKeyHeaders();
    headers.setContentType(contentType);
    return new HttpEntity<>(body, headers);
  }

  private HttpHeaders callerKeyHeaders() {
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, userApiKey.ofAuthenticatedUser());
    return headers;
  }
}
