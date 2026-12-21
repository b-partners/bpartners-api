package app.bpartners.api.service.analysis;

import static app.bpartners.api.service.utils.SecurityUtils.API_KEY_HEADER;
import static org.springframework.http.HttpMethod.GET;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Reads the 2D detections and 3D models that the analysis API monitored for a consumer, with the
 * key of this one.
 */
@Component
public class AnalysisMonitoringApi {
  private static final ParameterizedTypeReference<List<MonitoredRequest>> DETECTIONS =
      new ParameterizedTypeReference<>() {};

  private static final int PROJECT_PAGE_SIZE = 500;

  private final RestTemplate restTemplate;
  private final RestTemplate projectRestTemplate;
  private final String analysisBaseUrl;

  @Autowired
  public AnalysisMonitoringApi(
      RestTemplate restTemplate,
      @Value("${analysis.base.url}") String analysisBaseUrl,
      @Value("${analysis.project.lookup.timeout.seconds:5}") long projectLookupTimeoutInSeconds) {
    this(
        restTemplate,
        analysisBaseUrl,
        new RestTemplateBuilder()
            .errorHandler(restTemplate.getErrorHandler())
            .setConnectTimeout(Duration.ofSeconds(projectLookupTimeoutInSeconds))
            .setReadTimeout(Duration.ofSeconds(projectLookupTimeoutInSeconds))
            .build());
  }

  AnalysisMonitoringApi(
      RestTemplate restTemplate, String analysisBaseUrl, RestTemplate projectRestTemplate) {
    this.restTemplate = restTemplate;
    this.projectRestTemplate = projectRestTemplate;
    this.analysisBaseUrl = StringUtils.trimTrailingCharacter(analysisBaseUrl, '/');
  }

  /** A page, from 1, of the detections of the key owner since a datetime, newest first. */
  public List<MonitoredRequest> findAll(String apiKey, Instant from, int page, int pageSize) {
    var uri =
        monitoredRequestsUri()
            .queryParam("from", from)
            .queryParam("page", page)
            .queryParam("pageSize", pageSize)
            .build()
            .toUri();
    return restTemplate.exchange(uri, GET, requestOf(apiKey), DETECTIONS).getBody();
  }

  /** The detections of the key owner about a project, filtered by the non blank criteria. */
  public List<MonitoredRequest> findAllOfProject(
      String apiKey, String projectKey, String externalReference) {
    var uri = monitoredRequestsUri();
    if (StringUtils.hasText(projectKey)) {
      uri.queryParam("projectKey", projectKey);
    }
    if (StringUtils.hasText(externalReference)) {
      uri.queryParam("externalReference", externalReference);
    }
    var built = uri.queryParam("page", 1).queryParam("pageSize", PROJECT_PAGE_SIZE).build();
    return projectRestTemplate
        .exchange(built.encode().toUri(), GET, requestOf(apiKey), DETECTIONS)
        .getBody();
  }

  private UriComponentsBuilder monitoredRequestsUri() {
    return UriComponentsBuilder.fromUriString(analysisBaseUrl)
        .pathSegment("v1", "monitored-requests");
  }

  private HttpEntity<Void> requestOf(String apiKey) {
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, apiKey);
    return new HttpEntity<>(headers);
  }
}
