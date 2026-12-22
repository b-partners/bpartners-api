package app.bpartners.api.service.user.analysis;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.NO_CONTENT;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import app.bpartners.api.endpoint.RestTemplateConf;
import app.bpartners.api.model.User;
import app.bpartners.api.model.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class AnalysisApiKeyApiTest {
  private static final String BASE_URL = "http://analysis.local";
  private static final String ADMIN_KEY = "admin-key";

  RestTemplate restTemplate = new RestTemplateConf().restTemplate(new RestTemplateBuilder());
  MockRestServiceServer analysis = MockRestServiceServer.bindTo(restTemplate).build();
  AnalysisApiKeyApi subject = new AnalysisApiKeyApi(BASE_URL + "/", ADMIN_KEY, restTemplate);

  @Test
  void the_user_becomes_a_consumer_of_analysis_then_gets_a_key() {
    var userId = randomUUID().toString();
    var user =
        User.builder()
            .id(randomUUID().toString())
            .analysisConsumerId(userId)
            .firstName("John")
            .lastName("Doe")
            .email("john@doe.com")
            .build();
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId))
        .andExpect(method(GET))
        .andRespond(withStatus(NOT_FOUND));
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId))
        .andExpect(method(PUT))
        .andExpect(header("x-api-key", ADMIN_KEY))
        .andExpect(jsonPath("$.name").value("John Doe"))
        .andExpect(jsonPath("$.email").value("john@doe.com"))
        .andExpect(jsonPath("$.role").value("USER"))
        .andRespond(withSuccess("{\"id\":\"" + userId + "\"}", APPLICATION_JSON));
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys"))
        .andExpect(method(POST))
        .andExpect(header("x-api-key", ADMIN_KEY))
        .andRespond(withSuccess("{\"id\":\"k1\",\"key\":\"user-key\"}", APPLICATION_JSON));

    var created = subject.createAnalysisApiKeys(user);

    assertEquals("user-key", created.getFirst().getKey());
    analysis.verify();
  }

  @Test
  void an_existing_consumer_is_left_untouched() {
    var userId = randomUUID().toString();
    var user = User.builder().id(randomUUID().toString()).analysisConsumerId(userId).build();
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId))
        .andExpect(method(GET))
        .andRespond(withSuccess("{}", APPLICATION_JSON));
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys"))
        .andExpect(method(POST))
        .andRespond(withSuccess("{\"key\":\"user-key\"}", APPLICATION_JSON));

    subject.createAnalysisApiKeys(user);

    analysis.verify();
  }

  @Test
  void the_consumer_of_an_email_is_found_without_the_admin_ones() {
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers?email=John%2Bbp%40doe.com"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", ADMIN_KEY))
        .andRespond(
            withSuccess(
                "[{\"id\":\"admin\",\"email\":\"john+bp@doe.com\",\"role\":\"ADMIN\"},"
                    + "{\"id\":\"c1\",\"email\":\"john+bp@doe.com\",\"role\":\"USER\"},"
                    + "{\"id\":\"c2\",\"email\":\"other@doe.com\",\"role\":\"USER\"}]",
                APPLICATION_JSON));

    assertEquals("c1", subject.findConsumerIdByEmail("John+bp@doe.com").orElseThrow());
  }

  @Test
  void several_consumers_of_one_email_are_not_chosen_between() {
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers?email=john%40doe.com"))
        .andRespond(
            withSuccess(
                "[{\"id\":\"c1\",\"email\":\"john@doe.com\"},"
                    + "{\"id\":\"c2\",\"email\":\"john@doe.com\"}]",
                APPLICATION_JSON));

    assertThrows(ApiException.class, () -> subject.findConsumerIdByEmail("john@doe.com"));
  }

  @Test
  void a_user_without_email_has_no_consumer_to_find() {
    assertTrue(subject.findConsumerIdByEmail(null).isEmpty());
  }

  @Test
  void a_user_without_consumer_id_cannot_get_a_key() {
    var user = User.builder().id(randomUUID().toString()).build();

    assertThrows(ApiException.class, () -> subject.createAnalysisApiKeys(user));
  }

  @Test
  void a_missing_key_in_the_answer_is_a_server_exception() {
    var userId = randomUUID().toString();
    var user =
        User.builder()
            .id(randomUUID().toString())
            .analysisConsumerId(userId)
            .firstName("John")
            .lastName("Doe")
            .email("john@doe.com")
            .build();
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId))
        .andRespond(withSuccess("{}", APPLICATION_JSON));
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys"))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    assertThrows(ApiException.class, () -> subject.createAnalysisApiKeys(user));
  }

  @Test
  void the_key_of_a_consumer_is_revoked_by_its_id() {
    var userId = randomUUID().toString();
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", ADMIN_KEY))
        .andRespond(
            withSuccess(
                "[{\"id\":\"k0\",\"key\":\"other\"},{\"id\":\"k1\",\"key\":\"key-to-revoke\"}]",
                APPLICATION_JSON));
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys/k1"))
        .andExpect(method(DELETE))
        .andExpect(header("x-api-key", ADMIN_KEY))
        .andRespond(withStatus(NO_CONTENT));

    var revoked = subject.requestAnalysisApiKeyRevocation(userId, "key-to-revoke");

    assertEquals("key-to-revoke", revoked.keyValue());
    analysis.verify();
  }

  @Test
  void an_unknown_key_cannot_be_revoked() {
    var userId = randomUUID().toString();
    analysis
        .expect(requestTo(BASE_URL + "/v1/consumers/" + userId + "/api-keys"))
        .andRespond(withSuccess("[{\"id\":\"k0\",\"key\":\"other\"}]", APPLICATION_JSON));

    assertThrows(ApiException.class, () -> subject.requestAnalysisApiKeyRevocation(userId, "nope"));
  }

  @Test
  void key_accepted_by_analysis_is_recognized() {
    analysis
        .expect(requestTo(BASE_URL + "/v1/whoami"))
        .andExpect(method(GET))
        .andExpect(header("x-api-key", "key"))
        .andRespond(withSuccess("{}", APPLICATION_JSON));

    assertTrue(subject.isRecognized("key"));
  }

  @Test
  void key_rejected_with_403_is_not_recognized() {
    analysis.expect(requestTo(BASE_URL + "/v1/whoami")).andRespond(withStatus(FORBIDDEN));

    assertFalse(subject.isRecognized("key"));
  }

  @Test
  void server_errors_are_not_an_answer_about_the_key() {
    analysis
        .expect(requestTo(BASE_URL + "/v1/whoami"))
        .andRespond(withStatus(org.springframework.http.HttpStatus.BAD_GATEWAY));

    assertThrows(ApiException.class, () -> subject.isRecognized("key"));
  }

  @Test
  void other_client_errors_do_not_make_the_key_unrecognized() {
    analysis.expect(requestTo(BASE_URL + "/v1/whoami")).andRespond(withStatus(NOT_FOUND));

    assertTrue(subject.isRecognized("key"));
  }
}
