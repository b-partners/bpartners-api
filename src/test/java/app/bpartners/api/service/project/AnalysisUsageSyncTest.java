package app.bpartners.api.service.project;

import static app.bpartners.api.model.project.AnalysisProjectStep.MODEL_3D;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import app.bpartners.api.model.User;
import app.bpartners.api.model.UserAnalysisApiKey;
import app.bpartners.api.model.detection.DetectionTracking;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.analysis.AnalysisMonitoringApi;
import app.bpartners.api.service.analysis.ApiKeyHasher;
import app.bpartners.api.service.analysis.MonitoredRequest;
import app.bpartners.api.service.detection.DetectionTrackingService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestClientException;

class AnalysisUsageSyncTest {
  AnalysisMonitoringApi monitoringApi = mock();
  ApiKeyHasher apiKeyHasher = mock();
  UserAnalysisApiKeyRepository analysisApiKeyRepository = mock();
  UserRepository userRepository = mock();
  DetectionTrackingService detectionTrackingService = mock();
  AnalysisProjectService analysisProjectService = mock();
  AnalysisUsageSync subject =
      new AnalysisUsageSync(
          monitoringApi,
          apiKeyHasher,
          analysisApiKeyRepository,
          userRepository,
          detectionTrackingService,
          analysisProjectService,
          7);

  String userId = randomUUID().toString();

  private UserAnalysisApiKey key(boolean enabled) {
    var key = mock(UserAnalysisApiKey.class);
    when(key.isEnabled()).thenReturn(enabled);
    when(key.getApiKey()).thenReturn("the-key");
    return key;
  }

  private void keysOfUser(UserAnalysisApiKey key) {
    when(analysisApiKeyRepository.getAllByUserId(userId)).thenReturn(List.of(key));
  }

  private MonitoredRequest request(String method, String path, int status) {
    return new MonitoredRequest(method, path, status, Instant.now());
  }

  private void monitored(List<MonitoredRequest> requests) {
    when(apiKeyHasher.sha256Hex("the-key")).thenReturn("hash");
    when(monitoringApi.findAllByApiKeyHash(eq("hash"), any(), eq(1), anyInt()))
        .thenReturn(requests);
  }

  @Test
  void using_the_result_of_a_detection_registers_its_2d_analysis() {
    var user = mock(User.class);
    when(userRepository.getById(userId)).thenReturn(user);
    keysOfUser(key(true));
    monitored(List.of(request("POST", "/v1/detections/d1/image", 200)));

    subject.sync(userId);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<DetectionTracking>> captor = ArgumentCaptor.forClass(List.class);
    verify(detectionTrackingService).computeTrackingWithUserActivity(captor.capture());
    var tracking = captor.getValue().getFirst();
    assertEquals("d1", tracking.detectionIdentifier());
    assertEquals("detection:d1", tracking.projectKey());
    assertEquals(user, tracking.user());
  }

  @Test
  void using_the_intersections_of_a_3d_model_registers_its_3d_step() {
    keysOfUser(key(true));
    monitored(List.of(request("PUT", "/geo-jobs/3d/t1/intersections", 200)));

    subject.sync(userId);

    verify(analysisProjectService)
        .register(userId, "city-json:t1", null, MODEL_3D, "Modèle 3D : city-json:t1", null);
  }

  @Test
  void a_failed_request_or_a_mere_read_registers_nothing() {
    keysOfUser(key(true));
    monitored(
        List.of(
            request("POST", "/v1/detections/d1/image", 502),
            request("GET", "/v1/detections/d1", 200),
            request("GET", "/v1/3d/t1", 200),
            request("GET", "/v1/geocode", 200)));

    subject.sync(userId);

    verifyNoInteractions(detectionTrackingService, analysisProjectService);
  }

  @Test
  void a_disabled_key_is_not_read() {
    keysOfUser(key(false));

    subject.sync(userId);

    verifyNoInteractions(monitoringApi);
  }

  @Test
  void a_full_page_makes_the_next_page_read() {
    keysOfUser(key(true));
    when(apiKeyHasher.sha256Hex("the-key")).thenReturn("hash");
    var fullPage =
        new ArrayList<>(
            IntStream.range(0, 500).mapToObj(i -> request("GET", "/v1/geocode", 200)).toList());
    when(monitoringApi.findAllByApiKeyHash(eq("hash"), any(), eq(1), eq(500))).thenReturn(fullPage);
    when(monitoringApi.findAllByApiKeyHash(eq("hash"), any(), eq(2), eq(500)))
        .thenReturn(List.of());

    subject.sync(userId);

    verify(monitoringApi, times(2)).findAllByApiKeyHash(eq("hash"), any(), anyInt(), eq(500));
    verify(monitoringApi, never()).findAllByApiKeyHash(eq("hash"), any(), eq(3), anyInt());
  }

  @Test
  void an_unreachable_analysis_does_not_fail_the_sync() {
    keysOfUser(key(true));
    when(apiKeyHasher.sha256Hex("the-key")).thenReturn("hash");
    when(monitoringApi.findAllByApiKeyHash(eq("hash"), any(), anyInt(), anyInt()))
        .thenThrow(new RestClientException("down"));

    subject.sync(userId);

    verifyNoInteractions(detectionTrackingService, analysisProjectService);
  }
}
