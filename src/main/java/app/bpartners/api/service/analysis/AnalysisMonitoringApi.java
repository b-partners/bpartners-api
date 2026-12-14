package app.bpartners.api.service.analysis;

import static app.bpartners.api.service.utils.SecurityUtils.API_KEY_HEADER;
import static org.springframework.http.HttpMethod.GET;

import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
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
  private static final ParameterizedTypeReference<List<MonitoredDetection>> DETECTIONS =
      new ParameterizedTypeReference<>() {};

  private final RestTemplate restTemplate;
  private final String analysisBaseUrl;

  public AnalysisMonitoringApi(
      RestTemplate restTemplate, @Value("${analysis.base.url}") String analysisBaseUrl) {
    this.restTemplate = restTemplate;
    this.analysisBaseUrl = StringUtils.trimTrailingCharacter(analysisBaseUrl, '/');
  }

  /** A page, from 1, of the detections of the key owner since a datetime, newest first. */
  public List<MonitoredDetection> findAll(String apiKey, Instant from, int page, int pageSize) {
    var uri =
        UriComponentsBuilder.fromUriString(analysisBaseUrl)
            .pathSegment("v1", "monitored-detections")
            .queryParam("from", from)
            .queryParam("page", page)
            .queryParam("pageSize", pageSize)
            .build()
            .toUri();
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, apiKey);
    return restTemplate.exchange(uri, GET, new HttpEntity<>(headers), DETECTIONS).getBody();
  }
}
