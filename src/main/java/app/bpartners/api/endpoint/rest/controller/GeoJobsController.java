package app.bpartners.api.endpoint.rest.controller;

import static org.springframework.http.HttpHeaders.CONTENT_TYPE;

import app.bpartners.api.endpoint.rest.model.GeoJobsCreateRoofIntersections;
import app.bpartners.api.service.geojobs.GeoJobsBridge;
import jakarta.servlet.http.HttpServletRequest;
import lombok.AllArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@AllArgsConstructor
public class GeoJobsController {
  private final GeoJobsBridge geoJobsBridge;

  @GetMapping("/geo-jobs/detections/{id}")
  public ResponseEntity<String> getGeoJobsDetection(@PathVariable("id") String detectionId) {
    return geoJobsBridge.getDetection(detectionId);
  }

  @PutMapping("/geo-jobs/detections/{id}/roofs/properties")
  public ResponseEntity<String> computeGeoJobsDetectionRoofsProperties(
      @PathVariable("id") String detectionId) {
    return geoJobsBridge.computeDetectionRoofsProperties(detectionId);
  }

  @PostMapping("/geo-jobs/detections/{id}/image")
  public ResponseEntity<String> uploadGeoJobsDetectionImage(
      @PathVariable("id") String detectionId,
      @RequestHeader(CONTENT_TYPE) MediaType imageType,
      @RequestBody byte[] image) {
    return geoJobsBridge.uploadDetectionImage(detectionId, image, imageType);
  }

  @PostMapping("/geo-jobs/detections/{id}/pdf")
  public ResponseEntity<String> uploadGeoJobsDetectionPdf(
      @PathVariable("id") String detectionId,
      @RequestHeader(CONTENT_TYPE) MediaType pdfType,
      @RequestBody byte[] pdf) {
    return geoJobsBridge.uploadDetectionPdf(detectionId, pdf, pdfType);
  }

  @GetMapping("/geo-jobs/3d/{id}")
  public ResponseEntity<String> getGeoJobsThreeD(@PathVariable("id") String threeDId) {
    return geoJobsBridge.getThreeD(threeDId);
  }

  @PostMapping("/geo-jobs/3d/{id}/sync")
  public ResponseEntity<String> requestGeoJobsThreeD(
      @PathVariable("id") String threeDId, @RequestBody byte[] request) {
    return geoJobsBridge.requestThreeD(threeDId, request);
  }

  @PutMapping("/geo-jobs/3d/{id}/intersections")
  public ResponseEntity<String> computeGeoJobsThreeDIntersections(
      @PathVariable("id") String threeDId,
      @RequestBody GeoJobsCreateRoofIntersections roofIntersections) {
    return geoJobsBridge.computeThreeDIntersections(threeDId, roofIntersections);
  }

  @GetMapping("/geo-jobs/coverage")
  public ResponseEntity<String> getGeoJobsCoverage(HttpServletRequest request) {
    return geoJobsBridge.getCoverage(request.getQueryString());
  }

  @GetMapping("/geo-jobs/geocode")
  public ResponseEntity<String> getGeoJobsGeocode(HttpServletRequest request) {
    return geoJobsBridge.getGeocode(request.getQueryString());
  }
}
