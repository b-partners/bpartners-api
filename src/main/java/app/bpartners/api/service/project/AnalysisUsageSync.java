package app.bpartners.api.service.project;

import static app.bpartners.api.model.project.AnalysisProjectStep.MODEL_3D;
import static java.time.Instant.now;
import static java.util.UUID.randomUUID;

import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.model.detection.DetectionInitiator;
import app.bpartners.api.model.detection.DetectionTracking;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.analysis.AnalysisMonitoringApi;
import app.bpartners.api.service.analysis.ApiKeyHasher;
import app.bpartners.api.service.analysis.MonitoredRequest;
import app.bpartners.api.service.detection.DetectionTrackingService;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Registers the projects that a user consumed, from the requests that the analysis API monitored
 * for its api keys. The first successful use of the result of a 2D detection (roofs properties,
 * image or pdf) registers its 2D analysis, the first successful 3D intersections request registers
 * its 3D model. Registering a step already done changes nothing, so the same requests may be read
 * again.
 */
@Slf4j
@Component
public class AnalysisUsageSync {
  private static final int PAGE_SIZE = 500;
  private static final int MAX_PAGES = 20;
  private static final Pattern DETECTION_RESULT_USE =
      Pattern.compile("^(?:/v1)?(?:/geo-jobs)?/detections/([^/]+)/(?:roofs/properties|image|pdf)$");
  private static final Pattern THREE_D_RESULT_USE =
      Pattern.compile("^(?:/v1)?(?:/geo-jobs)?/3d/([^/]+)/intersections$");

  private final AnalysisMonitoringApi monitoringApi;
  private final ApiKeyHasher apiKeyHasher;
  private final UserAnalysisApiKeyRepository analysisApiKeyRepository;
  private final UserRepository userRepository;
  private final DetectionTrackingService detectionTrackingService;
  private final AnalysisProjectService analysisProjectService;
  private final Duration window;

  public AnalysisUsageSync(
      AnalysisMonitoringApi monitoringApi,
      ApiKeyHasher apiKeyHasher,
      UserAnalysisApiKeyRepository analysisApiKeyRepository,
      UserRepository userRepository,
      DetectionTrackingService detectionTrackingService,
      AnalysisProjectService analysisProjectService,
      @Value("${analysis.usage.sync.window.days:7}") long windowInDays) {
    this.monitoringApi = monitoringApi;
    this.apiKeyHasher = apiKeyHasher;
    this.analysisApiKeyRepository = analysisApiKeyRepository;
    this.userRepository = userRepository;
    this.detectionTrackingService = detectionTrackingService;
    this.analysisProjectService = analysisProjectService;
    this.window = Duration.ofDays(windowInDays);
  }

  /** Registers what the analysis API monitored for the keys of the user, within the window. */
  public void sync(String userId) {
    try {
      analysisApiKeyRepository.getAllByUserId(userId).stream()
          .filter(UserAnalysisApiKey::isEnabled)
          .forEach(key -> sync(userId, key));
    } catch (RestClientException e) {
      log.warn("Unable to read the requests monitored by analysis for User(id={})", userId, e);
    }
  }

  private void sync(String userId, UserAnalysisApiKey key) {
    var apiKeyHash = apiKeyHasher.sha256Hex(key.getApiKey());
    var from = now().minus(window);
    for (var page = 1; page <= MAX_PAGES; page++) {
      var requests = monitoringApi.findAllByApiKeyHash(apiKeyHash, from, page, PAGE_SIZE);
      requests.stream().filter(MonitoredRequest::isSuccessful).forEach(r -> register(userId, r));
      if (requests.size() < PAGE_SIZE) {
        return;
      }
    }
  }

  private void register(String userId, MonitoredRequest request) {
    var detection = DETECTION_RESULT_USE.matcher(request.path());
    if (detection.matches()) {
      registerAnalysis2d(userId, detection.group(1));
      return;
    }
    var threeD = THREE_D_RESULT_USE.matcher(request.path());
    if (threeD.matches()) {
      var projectKey = "city-json:" + threeD.group(1);
      analysisProjectService.register(
          userId, projectKey, null, MODEL_3D, "Modèle 3D : " + projectKey, null);
    }
  }

  private void registerAnalysis2d(String userId, String detectionId) {
    detectionTrackingService.computeTrackingWithUserActivity(
        List.of(
            new DetectionTracking(
                randomUUID().toString(),
                detectionId,
                null,
                now(),
                new DetectionInitiator(null, null, null),
                userRepository.getById(userId),
                detectionId,
                "detection:" + detectionId,
                null)));
  }
}
