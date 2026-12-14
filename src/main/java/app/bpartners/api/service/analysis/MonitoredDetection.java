package app.bpartners.api.service.analysis;

import java.time.Instant;

/** A 2D detection or a 3D model performed for a consumer, as the analysis API monitored it. */
public record MonitoredDetection(
    String id,
    String consumerId,
    Type type,
    String projectKey,
    String externalReference,
    String address,
    String zone,
    Instant creationDatetime) {
  public enum Type {
    DETECTION_2D,
    MODEL_3D
  }
}
