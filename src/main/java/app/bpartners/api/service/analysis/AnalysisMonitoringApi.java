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

/** Reads the requests that the analysis API monitored, with its admin key. */
@Component
public class AnalysisMonitoringApi {
  private static final ParameterizedTypeReference<List<MonitoredRequest>> REQUESTS =
      new ParameterizedTypeReference<>() {};

  private final RestTemplate restTemplate;
  private final String analysisBaseUrl;
  private final String analysisAdminApiKey;

  public AnalysisMonitoringApi(
      RestTemplate restTemplate,
      @Value("${analysis.base.url}") String analysisBaseUrl,
      @Value("${analysis.admin.api.key}") String analysisAdminApiKey) {
    this.restTemplate = restTemplate;
    this.analysisBaseUrl = StringUtils.trimTrailingCharacter(analysisBaseUrl, '/');
    this.analysisAdminApiKey = analysisAdminApiKey;
  }

  /** A page, from 1, of the requests made with the api key since a datetime, newest first. */
  public List<MonitoredRequest> findAllByApiKeyHash(
      String apiKeyHash, Instant from, int page, int pageSize) {
    var uri =
        UriComponentsBuilder.fromUriString(analysisBaseUrl)
            .pathSegment("v1", "monitored-requests")
            .queryParam("apiKeyHash", apiKeyHash)
            .queryParam("from", from)
            .queryParam("page", page)
            .queryParam("pageSize", pageSize)
            .build()
            .toUri();
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, analysisAdminApiKey);
    return restTemplate.exchange(uri, GET, new HttpEntity<>(headers), REQUESTS).getBody();
  }
}
