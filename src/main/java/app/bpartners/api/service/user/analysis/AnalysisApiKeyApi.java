package app.bpartners.api.service.user.analysis;

import static app.bpartners.api.model.exception.ApiException.ExceptionType.SERVER_EXCEPTION;
import static java.time.Instant.now;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import app.bpartners.api.model.User;
import app.bpartners.api.model.exception.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Each user of the dashboard is a consumer of the analysis API, under its analysis consumer id,
 * which owns its api keys. The admin key only reads or creates the consumers, and creates their
 * keys.
 */
@Component
public class AnalysisApiKeyApi {
  private static final String API_KEY_HEADER = "x-api-key";
  private static final String DASHBOARD_KEY_LABEL = "dashboard";
  private static final String ADMIN_ROLE = "ADMIN";

  private final String analysisBaseUrl;
  private final String analysisAdminApiKey;
  private final RestTemplate restTemplate;

  public AnalysisApiKeyApi(
      @Value("${analysis.base.url}") String analysisBaseUrl,
      @Value("${analysis.admin.api.key}") String analysisAdminApiKey,
      RestTemplate restTemplate) {
    this.analysisBaseUrl = StringUtils.trimTrailingCharacter(analysisBaseUrl, '/');
    this.analysisAdminApiKey = analysisAdminApiKey;
    this.restTemplate = restTemplate;
  }

  public Optional<String> findConsumerIdByEmail(String email) {
    if (!StringUtils.hasText(email)) {
      return Optional.empty();
    }
    var uri =
        UriComponentsBuilder.fromUriString(analysisBaseUrl + "/v1/consumers")
            .queryParam("email", "{email}")
            .encode()
            .buildAndExpand(email.trim())
            .toUri();
    var consumers =
        restTemplate
            .exchange(
                uri,
                GET,
                new HttpEntity<>(adminHeaders()),
                new ParameterizedTypeReference<List<Map<String, Object>>>() {})
            .getBody();
    var consumerIds =
        consumers == null
            ? List.<String>of()
            : consumers.stream()
                .filter(consumer -> email.trim().equalsIgnoreCase((String) consumer.get("email")))
                .filter(consumer -> !ADMIN_ROLE.equals(consumer.get("role")))
                .map(consumer -> consumer.get("id").toString())
                .toList();
    if (consumerIds.size() > 1) {
      throw new ApiException(
          SERVER_EXCEPTION,
          "Several analysis consumers share the email " + email + ": " + consumerIds);
    }
    return consumerIds.stream().findFirst();
  }

  /** Creates the consumer of the user if it is unknown, then a key for it. */
  public List<CreatedAnalysisApiKey> createAnalysisApiKeys(User user) {
    if (user.getAnalysisConsumerId() == null) {
      throw new ApiException(
          SERVER_EXCEPTION, user.describe() + " has no analysis consumer id yet");
    }
    var consumerUrl = analysisBaseUrl + "/v1/consumers/" + user.getAnalysisConsumerId();
    if (!consumerExists(consumerUrl)) {
      restTemplate.exchange(
          consumerUrl,
          PUT,
          new HttpEntity<>(consumerOf(user), adminHeaders()),
          new ParameterizedTypeReference<Map<String, Object>>() {});
    }

    var created =
        restTemplate
            .exchange(
                consumerUrl + "/api-keys",
                POST,
                new HttpEntity<>(Map.of("label", DASHBOARD_KEY_LABEL), adminHeaders()),
                new ParameterizedTypeReference<Map<String, Object>>() {})
            .getBody();
    if (created == null || created.get("key") == null) {
      throw new ApiException(
          SERVER_EXCEPTION, "Analysis api failed to create the api key of " + user.describe());
    }
    return List.of(new CreatedAnalysisApiKey(created.get("key").toString(), now()));
  }

  public boolean isRecognized(String apiKey) {
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, apiKey);
    try {
      restTemplate.exchange(
          analysisBaseUrl + "/v1/whoami", GET, new HttpEntity<>(headers), String.class);
      return true;
    } catch (ApiException e) {
      var status = e.getStatusCode();
      if (status == null || !status.is4xxClientError()) {
        throw e;
      }
      return !FORBIDDEN.equals(status);
    }
  }

  /** Revokes a key of the analysis consumer. */
  public RevokedAnalysisApiKey requestAnalysisApiKeyRevocation(
      String consumerId, String apiKeyToRevoke) {
    var keysUrl = analysisBaseUrl + "/v1/consumers/" + consumerId + "/api-keys";
    var keys =
        restTemplate
            .exchange(
                keysUrl,
                GET,
                new HttpEntity<>(adminHeaders()),
                new ParameterizedTypeReference<List<Map<String, Object>>>() {})
            .getBody();
    var keyId =
        keys == null
            ? null
            : keys.stream()
                .filter(key -> apiKeyToRevoke.equals(key.get("key")))
                .map(key -> key.get("id").toString())
                .findFirst()
                .orElse(null);
    if (keyId == null) {
      throw new ApiException(
          SERVER_EXCEPTION, "Analysis api does not know the key to revoke of " + consumerId);
    }
    restTemplate.exchange(
        keysUrl + "/" + keyId, DELETE, new HttpEntity<>(adminHeaders()), Void.class);
    return new RevokedAnalysisApiKey(apiKeyToRevoke, now());
  }

  private boolean consumerExists(String consumerUrl) {
    try {
      restTemplate.exchange(consumerUrl, GET, new HttpEntity<>(adminHeaders()), String.class);
      return true;
    } catch (ApiException e) {
      if (!NOT_FOUND.equals(e.getStatusCode())) {
        throw e;
      }
      return false;
    }
  }

  private Map<String, Object> consumerOf(User user) {
    var consumer = new java.util.HashMap<String, Object>();
    consumer.put("name", user.getName());
    consumer.put("email", user.getEmail());
    consumer.put("enabled", true);
    consumer.put("role", "USER");
    return consumer;
  }

  private HttpHeaders adminHeaders() {
    var headers = new HttpHeaders();
    headers.add(API_KEY_HEADER, analysisAdminApiKey);
    return headers;
  }
}
