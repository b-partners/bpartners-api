package app.bpartners.api.service.project;

import static app.bpartners.api.model.project.AnalysisProjectStep.MODEL_3D;
import static java.time.Instant.now;
import static java.util.UUID.randomUUID;

import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.model.detection.DetectionInitiator;
import app.bpartners.api.model.detection.DetectionTracking;
import app.bpartners.api.model.exception.ApiException;
import app.bpartners.api.model.project.AnalysisProjectDescription;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.analysis.AnalysisMonitoringApi;
import app.bpartners.api.service.analysis.MonitoredRequest;
import app.bpartners.api.service.detection.DetectionTrackingService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Builds the projects of a user from the 2D detections and the 3D models that the analysis API
 * monitored for the user, read with its own api keys. The analysis API knows no project: a 2D
 * detection and a 3D model about the same place carry the same project key, or the same external
 * reference, and so land in the same project. Registering what is already registered changes
 * nothing, so the same detections may be read again.
 */
@Slf4j
@Component
public class AnalysisUsageSync {
  private static final int PAGE_SIZE = 500;
  private static final int MAX_PAGES = 200;

  private final AnalysisMonitoringApi monitoringApi;
  private final UserAnalysisApiKeyRepository analysisApiKeyRepository;
  private final UserRepository userRepository;
  private final DetectionTrackingService detectionTrackingService;
  private final AnalysisProjectService analysisProjectService;
  private final Duration window;
  private final Duration overlap;

  public AnalysisUsageSync(
      AnalysisMonitoringApi monitoringApi,
      UserAnalysisApiKeyRepository analysisApiKeyRepository,
      UserRepository userRepository,
      DetectionTrackingService detectionTrackingService,
      AnalysisProjectService analysisProjectService,
      @Value("${analysis.usage.sync.window.days:7}") long windowInDays,
      @Value("${analysis.usage.sync.overlap.minutes:60}") long overlapInMinutes) {
    this.monitoringApi = monitoringApi;
    this.analysisApiKeyRepository = analysisApiKeyRepository;
    this.userRepository = userRepository;
    this.detectionTrackingService = detectionTrackingService;
    this.analysisProjectService = analysisProjectService;
    this.window = Duration.ofDays(windowInDays);
    this.overlap = Duration.ofMinutes(overlapInMinutes);
  }

  /**
   * Registers what the analysis API monitored for the keys of the user since the last sync of each
   * key, or within the window for a key never synced.
   */
  public void sync(String userId) {
    try {
      analysisApiKeyRepository.getAllByUserId(userId).stream()
          .filter(UserAnalysisApiKey::isEnabled)
          .forEach(key -> syncKey(userId, key));
    } catch (RestClientException | ApiException e) {
      log.warn("Unable to read the requests monitored by analysis for User(id={})", userId, e);
    }
  }

  public void syncProject(String userId, String projectKey, String externalReference) {
    if (isBlank(projectKey) && isBlank(externalReference)) {
      return;
    }
    try {
      analysisApiKeyRepository.getAllByUserId(userId).stream()
          .filter(UserAnalysisApiKey::isEnabled)
          .forEach(key -> syncProject(userId, key, projectKey, externalReference));
    } catch (RestClientException | ApiException e) {
      log.warn("Unable to read the requests monitored by analysis for User(id={})", userId, e);
    }
  }

  public void register(String userId, MonitoredRequest detection) {
    switch (detection.type()) {
      case DETECTION_2D -> registerAnalysis2d(userId, detection);
      case MODEL_3D -> registerModel3d(userId, detection);
    }
  }

  private void syncProject(
      String userId, UserAnalysisApiKey key, String projectKey, String externalReference) {
    try {
      monitoringApi
          .findAllOfProject(key.getApiKey(), projectKey, externalReference)
          .forEach(detection -> register(userId, detection));
    } catch (RestClientException | ApiException e) {
      log.warn(
          "Unable to read the requests monitored by analysis for User(id={}) project {}",
          userId,
          isBlank(projectKey) ? externalReference : projectKey,
          e);
    }
  }

  private boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private void syncKey(String userId, UserAnalysisApiKey key) {
    var startedAt = now();
    try {
      if (readAll(userId, key, fromOf(key, startedAt))) {
        analysisApiKeyRepository.save(key.toBuilder().usageSyncedDatetime(startedAt).build());
      } else {
        log.warn(
            "Analysis usage of User(id={}) exceeds {} pages, the sync cursor is not moved",
            userId,
            MAX_PAGES);
      }
    } catch (RestClientException | ApiException e) {
      log.warn("Unable to read the requests monitored by analysis for User(id={})", userId, e);
    }
  }

  private Instant fromOf(UserAnalysisApiKey key, Instant startedAt) {
    var syncedAt = key.getUsageSyncedDatetime();
    return syncedAt == null ? startedAt.minus(window) : syncedAt.minus(overlap);
  }

  private boolean readAll(String userId, UserAnalysisApiKey key, Instant from) {
    for (var page = 1; page <= MAX_PAGES; page++) {
      var detections = monitoringApi.findAll(key.getApiKey(), from, page, PAGE_SIZE);
      detections.forEach(detection -> register(userId, detection));
      if (detections.size() < PAGE_SIZE) {
        return true;
      }
    }
    return false;
  }

  private void registerAnalysis2d(String userId, MonitoredRequest detection) {
    detectionTrackingService.computeTrackingWithUserActivity(
        List.of(
            new DetectionTracking(
                randomUUID().toString(),
                detection.zone(),
                detection.address(),
                detection.creationDatetime(),
                new DetectionInitiator(null, null, null),
                userRepository.getById(userId),
                detection.id(),
                detection.projectKey(),
                detection.externalReference())));
  }

  private void registerModel3d(String userId, MonitoredRequest detection) {
    var address = detection.address();
    analysisProjectService.register(
        userId,
        detection.projectKey(),
        detection.externalReference(),
        MODEL_3D,
        "Modèle 3D : " + (address == null ? detection.projectKey() : address),
        AnalysisProjectDescription.ofAddress(address));
  }
}
