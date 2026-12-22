package app.bpartners.api.service.project;

import static app.bpartners.api.model.exception.ApiException.ExceptionType.SERVER_EXCEPTION;
import static app.bpartners.api.model.project.AnalysisProjectStep.MODEL_3D;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import app.bpartners.api.model.exception.ApiException;
import app.bpartners.api.model.project.AnalysisProjectDescription;
import app.bpartners.api.repository.UserAnalysisApiKeyRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.service.analysis.AnalysisMonitoringApi;
import app.bpartners.api.service.analysis.MonitoredRequest;
import app.bpartners.api.service.detection.DetectionTrackingService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestClientException;

class AnalysisUsageSyncTest {
  AnalysisMonitoringApi monitoringApi = mock();
  UserAnalysisApiKeyRepository analysisApiKeyRepository = mock();
  UserRepository userRepository = mock();
  DetectionTrackingService detectionTrackingService = mock();
  AnalysisProjectService analysisProjectService = mock();
  AnalysisUsageSync subject =
      new AnalysisUsageSync(
          monitoringApi,
          analysisApiKeyRepository,
          userRepository,
          detectionTrackingService,
          analysisProjectService,
          7,
          60);

  String userId = randomUUID().toString();

  private UserAnalysisApiKey key(boolean enabled) {
    return UserAnalysisApiKey.builder().apiKey("the-key").enabled(enabled).build();
  }

  private void keysOfUser(UserAnalysisApiKey key) {
    when(analysisApiKeyRepository.getAllByUserId(userId)).thenReturn(List.of(key));
  }

  private MonitoredRequest detection(MonitoredRequest.Type type, String projectKey) {
    return new MonitoredRequest(
        randomUUID().toString(),
        randomUUID().toString(),
        type,
        projectKey,
        "ref",
        "1 rue de Paris",
        "zone",
        Instant.now());
  }

  private void monitored(List<MonitoredRequest> detections) {
    when(monitoringApi.findAll(eq("the-key"), any(), eq(1), anyInt())).thenReturn(detections);
  }

  @Test
  void a_monitored_2d_detection_registers_its_2d_analysis_under_its_project_key() {
    var user = mock(User.class);
    when(userRepository.getById(userId)).thenReturn(user);
    keysOfUser(key(true));
    var detection = detection(MonitoredRequest.Type.DETECTION_2D, "v1:abc");
    monitored(List.of(detection));

    subject.sync(userId);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<DetectionTracking>> captor = ArgumentCaptor.forClass(List.class);
    verify(detectionTrackingService).computeTrackingWithUserActivity(captor.capture());
    var tracking = captor.getValue().getFirst();
    assertEquals(detection.id(), tracking.detectionIdentifier());
    assertEquals("v1:abc", tracking.projectKey());
    assertEquals("ref", tracking.externalReference());
    assertEquals("1 rue de Paris", tracking.address());
    assertEquals("zone", tracking.zone());
    assertEquals(user, tracking.user());
  }

  @Test
  void a_monitored_3d_model_registers_its_3d_step_under_the_same_project_key() {
    keysOfUser(key(true));
    monitored(List.of(detection(MonitoredRequest.Type.MODEL_3D, "v1:abc")));

    subject.sync(userId);

    verify(analysisProjectService)
        .register(
            userId,
            "v1:abc",
            "ref",
            MODEL_3D,
            "Modèle 3D : 1 rue de Paris",
            AnalysisProjectDescription.ofAddress("1 rue de Paris"));
  }

  @Test
  void a_key_never_synced_is_read_within_the_window_and_its_cursor_is_saved() {
    var key = key(true);
    keysOfUser(key);
    monitored(List.of());
    var before = Instant.now();

    subject.sync(userId);

    var from = ArgumentCaptor.forClass(Instant.class);
    verify(monitoringApi).findAll(eq("the-key"), from.capture(), eq(1), anyInt());
    assertTrue(from.getValue().isBefore(before.minus(Duration.ofDays(7)).plusSeconds(5)));
    var saved = ArgumentCaptor.forClass(UserAnalysisApiKey.class);
    verify(analysisApiKeyRepository).save(saved.capture());
    assertTrue(!saved.getValue().getUsageSyncedDatetime().isBefore(before));
  }

  @Test
  void a_synced_key_is_read_from_its_cursor_with_the_overlap() {
    var syncedAt = Instant.now().minus(Duration.ofHours(3));
    keysOfUser(key(true).toBuilder().usageSyncedDatetime(syncedAt).build());
    monitored(List.of());

    subject.sync(userId);

    verify(monitoringApi)
        .findAll(eq("the-key"), eq(syncedAt.minus(Duration.ofMinutes(60))), eq(1), anyInt());
  }

  @Test
  void a_failed_read_does_not_move_the_cursor() {
    keysOfUser(key(true));
    when(monitoringApi.findAll(eq("the-key"), any(), anyInt(), anyInt()))
        .thenThrow(new RestClientException("down"));

    subject.sync(userId);

    verify(analysisApiKeyRepository, never()).save(any());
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
    var fullPage =
        new ArrayList<>(
            IntStream.range(0, 500)
                .mapToObj(i -> detection(MonitoredRequest.Type.MODEL_3D, "k" + i))
                .toList());
    when(monitoringApi.findAll(eq("the-key"), any(), eq(1), eq(500))).thenReturn(fullPage);
    when(monitoringApi.findAll(eq("the-key"), any(), eq(2), eq(500))).thenReturn(List.of());

    subject.sync(userId);

    verify(monitoringApi, times(2)).findAll(eq("the-key"), any(), anyInt(), eq(500));
    verify(monitoringApi, never()).findAll(eq("the-key"), any(), eq(3), anyInt());
  }

  @Test
  void a_key_rejected_by_analysis_does_not_fail_the_sync() {
    keysOfUser(key(true));
    when(monitoringApi.findAll(eq("the-key"), any(), anyInt(), anyInt()))
        .thenThrow(
            new ApiException(SERVER_EXCEPTION, "client exception with status 403 FORBIDDEN"));

    subject.sync(userId);

    verifyNoInteractions(detectionTrackingService, analysisProjectService);
  }

  @Test
  void an_unreachable_analysis_does_not_fail_the_sync() {
    keysOfUser(key(true));
    when(monitoringApi.findAll(eq("the-key"), any(), anyInt(), anyInt()))
        .thenThrow(new RestClientException("down"));

    subject.sync(userId);

    verifyNoInteractions(detectionTrackingService, analysisProjectService);
  }

  @Test
  void a_project_is_read_filtered_and_registered_without_moving_the_cursor() {
    keysOfUser(key(true));
    when(monitoringApi.findAllOfProject("the-key", "v1:abc", null))
        .thenReturn(List.of(detection(MonitoredRequest.Type.MODEL_3D, "v1:abc")));

    subject.syncProject(userId, "v1:abc", null);

    verify(analysisProjectService)
        .register(
            userId,
            "v1:abc",
            "ref",
            MODEL_3D,
            "Modèle 3D : 1 rue de Paris",
            AnalysisProjectDescription.ofAddress("1 rue de Paris"));
    verify(analysisApiKeyRepository, never()).save(any());
  }

  @Test
  void a_project_without_any_criterion_is_not_read() {
    subject.syncProject(userId, null, " ");

    verifyNoInteractions(monitoringApi, analysisApiKeyRepository);
  }

  @Test
  void a_project_read_failing_does_not_fail_the_caller() {
    keysOfUser(key(true));
    when(monitoringApi.findAllOfProject(eq("the-key"), any(), any()))
        .thenThrow(new RestClientException("timeout"));

    subject.syncProject(userId, "v1:abc", null);

    verifyNoInteractions(detectionTrackingService, analysisProjectService);
  }
}
