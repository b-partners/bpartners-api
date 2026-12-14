package app.bpartners.api.endpoint.rest.controller;

import app.bpartners.api.endpoint.rest.mapper.AnalysisProjectRestMapper;
import app.bpartners.api.endpoint.rest.model.AnalysisProject;
import app.bpartners.api.endpoint.rest.model.CreateDraftAnalysisProject;
import app.bpartners.api.model.BoundedPageSize;
import app.bpartners.api.model.PageFromOne;
import app.bpartners.api.model.project.AnalysisProjectPhase;
import app.bpartners.api.service.project.AnalysisProjectService;
import app.bpartners.api.service.project.AnalysisUsageSync;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AnalysisProjectController {
  private final AnalysisProjectService analysisProjectService;
  private final AnalysisUsageSync analysisUsageSync;
  private final AnalysisProjectRestMapper mapper;

  @GetMapping("/users/{userId}/analysisProjects")
  public List<AnalysisProject> listAnalysisProjects(
      @PathVariable String userId,
      @RequestParam(required = false) String projectKey,
      @RequestParam(required = false) String externalReference,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) PageFromOne page,
      @RequestParam(required = false) BoundedPageSize pageSize,
      @RequestParam(required = false)
          app.bpartners.api.endpoint.rest.model.AnalysisProjectPhase status) {
    analysisUsageSync.sync(userId);
    return analysisProjectService
        .list(userId, projectKey, externalReference, search, toDomain(status), page, pageSize)
        .stream()
        .map(mapper::toRest)
        .toList();
  }

  @GetMapping("/users/{userId}/analysisProjects/{projectKey}")
  public AnalysisProject getAnalysisProject(
      @PathVariable String userId,
      @PathVariable String projectKey,
      @RequestParam(required = false) String externalReference) {
    analysisUsageSync.sync(userId);
    return mapper.toRest(analysisProjectService.getStatus(userId, projectKey, externalReference));
  }

  @PutMapping("/users/{userId}/analysisProjects/{projectKey}")
  public AnalysisProject createDraftAnalysisProject(
      @PathVariable String userId,
      @PathVariable String projectKey,
      @RequestBody CreateDraftAnalysisProject body) {
    analysisProjectService.createDraft(
        userId,
        projectKey,
        body.getExternalReference(),
        mapper.toDescription(body),
        body.getAreaPictureId(),
        body.getProspectId());
    return mapper.toRest(
        analysisProjectService.getStatus(userId, projectKey, body.getExternalReference()));
  }

  private AnalysisProjectPhase toDomain(
      app.bpartners.api.endpoint.rest.model.AnalysisProjectPhase status) {
    return status == null ? null : AnalysisProjectPhase.valueOf(status.name());
  }
}
