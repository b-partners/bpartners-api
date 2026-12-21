package app.bpartners.api.endpoint.rest.controller;

import static org.springframework.http.HttpHeaders.CONTENT_TYPE;

import app.bpartners.api.endpoint.rest.model.GeoJobsCreateDetection;
import app.bpartners.api.endpoint.rest.model.GeoJobsCreateRoofIntersections;
import app.bpartners.api.endpoint.rest.model.GeoJobsProspect;
import app.bpartners.api.endpoint.rest.model.GeoJobsThreeDRequest;
import app.bpartners.api.endpoint.rest.security.AuthProvider;
import app.bpartners.api.service.analysis.AnalysisBridge;
import app.bpartners.api.service.project.AnalysisUsageSyncTrigger;
import jakarta.servlet.http.HttpServletRequest;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@Slf4j
@AnalysisRestController
@AllArgsConstructor
public class AnalysisController {
  private final AnalysisBridge analysisBridge;
  private final AnalysisUsageSyncTrigger usageSyncTrigger;

  private static void warnDeprecated(String endpoint, String replacement) {
    log.warn(
        "DEPRECATED: endpoint {} is still called by User(id={}). Use {} instead.",
        endpoint,
        AuthProvider.getAuthenticatedUserId(),
        replacement);
  }

  private ResponseEntity<String> requestUsageSync(ResponseEntity<String> response) {
    if (response.getStatusCode().is2xxSuccessful()) {
      usageSyncTrigger.request(AuthProvider.getAuthenticatedUserId());
    }
    return response;
  }

  @PostMapping("/detections/{id}/sync")
  public ResponseEntity<String> processAnalysisDetectionSynchronously(
      @PathVariable("id") String detectionId, @RequestBody GeoJobsCreateDetection detection) {
    warnDeprecated("POST /geo-jobs/detections/{id}/sync", "POST /geo-jobs/detections/{id}");
    return requestUsageSync(analysisBridge.processDetectionSynchronously(detectionId, detection));
  }

  @PostMapping("/detections/{id}")
  public ResponseEntity<String> processAnalysisDetection(
      @PathVariable("id") String detectionId, @RequestBody GeoJobsCreateDetection detection) {
    return requestUsageSync(analysisBridge.processDetection(detectionId, detection));
  }

  @PostMapping("/detections/{id}/notifications")
  public ResponseEntity<String> sendAnalysisDetectionNotifications(
      @PathVariable("id") String detectionId, @RequestBody GeoJobsProspect prospect) {
    return analysisBridge.sendDetectionNotifications(detectionId, prospect);
  }

  @GetMapping("/detections/{id}")
  public ResponseEntity<String> getAnalysisDetection(@PathVariable("id") String detectionId) {
    return analysisBridge.getDetection(detectionId);
  }

  @PutMapping("/detections/{id}/roofs/properties")
  public ResponseEntity<String> computeAnalysisDetectionRoofsProperties(
      @PathVariable("id") String detectionId) {
    return analysisBridge.computeDetectionRoofsProperties(detectionId);
  }

  @PostMapping("/detections/{id}/image")
  public ResponseEntity<String> uploadAnalysisDetectionImage(
      @PathVariable("id") String detectionId,
      @RequestHeader(CONTENT_TYPE) MediaType imageType,
      @RequestBody byte[] image) {
    return analysisBridge.uploadDetectionImage(detectionId, image, imageType);
  }

  @PostMapping("/detections/{id}/pdf")
  public ResponseEntity<String> uploadAnalysisDetectionPdf(
      @PathVariable("id") String detectionId,
      @RequestHeader(CONTENT_TYPE) MediaType pdfType,
      @RequestBody byte[] pdf) {
    return analysisBridge.uploadDetectionPdf(detectionId, pdf, pdfType);
  }

  @PostMapping("/detections/{id}/roofer/email")
  public ResponseEntity<String> sendAnalysisDetectionRooferEmail(
      @PathVariable("id") String detectionId, @RequestBody GeoJobsProspect prospect) {
    warnDeprecated(
        "POST /geo-jobs/detections/{id}/roofer/email",
        "POST /geo-jobs/detections/{id}/notifications");
    return analysisBridge.sendDetectionRooferEmail(detectionId, prospect);
  }

  @PostMapping("/3d/{id}/sync")
  public ResponseEntity<String> processAnalysisThreeDSynchronously(
      @PathVariable("id") String threeDId, @RequestBody GeoJobsThreeDRequest threeDRequest) {
    return requestUsageSync(analysisBridge.processThreeDSynchronously(threeDId, threeDRequest));
  }

  @GetMapping("/3d/{id}")
  public ResponseEntity<String> getAnalysisThreeD(@PathVariable("id") String threeDId) {
    return analysisBridge.getThreeD(threeDId);
  }

  @PutMapping("/3d/{id}/intersections")
  public ResponseEntity<String> computeAnalysisThreeDIntersections(
      @PathVariable("id") String threeDId,
      @RequestBody GeoJobsCreateRoofIntersections roofIntersections) {
    return analysisBridge.computeThreeDIntersections(threeDId, roofIntersections);
  }

  @GetMapping("/coverage")
  public ResponseEntity<String> getAnalysisCoverage(HttpServletRequest request) {
    return analysisBridge.getCoverage(request.getQueryString());
  }

  @GetMapping("/geocode")
  public ResponseEntity<String> getAnalysisGeocode(HttpServletRequest request) {
    return analysisBridge.getGeocode(request.getQueryString());
  }
}
