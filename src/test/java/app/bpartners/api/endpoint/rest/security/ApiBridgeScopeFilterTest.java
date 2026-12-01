package app.bpartners.api.endpoint.rest.security;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;

import app.bpartners.api.endpoint.rest.security.model.ApiBridgePrincipal;
import app.bpartners.api.endpoint.rest.security.model.Principal;
import app.bpartners.api.model.User;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

class ApiBridgeScopeFilterTest {
  ApiBridgeScopeFilter filter =
      new ApiBridgeScopeFilter(
          new OrRequestMatcher(
              new AntPathRequestMatcher("/llm/toiture"),
              new AntPathRequestMatcher("/geodata/geocode", GET.name()),
              new AntPathRequestMatcher("/geoserver/wms")));

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  private static void authenticateAs(Principal principal) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                principal, principal.getBearer(), principal.getAuthorities()));
  }

  private MockFilterChain filterRequest(String method, String path) throws Exception {
    return filterRequest(filter, method, path);
  }

  private static MockFilterChain filterRequest(
      ApiBridgeScopeFilter filter, String method, String path) throws Exception {
    var chain = new MockFilterChain();
    var request = new MockHttpServletRequest(method, path);
    request.setServletPath(path);
    filter.doFilter(request, new MockHttpServletResponse(), chain);
    return chain;
  }

  @Test
  void api_bridge_scoped_principal_is_accepted_on_api_bridge_paths() throws Exception {
    authenticateAs(new ApiBridgePrincipal("user-id", "token"));

    assertNotNull(filterRequest("POST", "/llm/toiture").getRequest());
    assertNotNull(filterRequest("GET", "/geodata/geocode").getRequest());
    assertNotNull(filterRequest("GET", "/geoserver/wms").getRequest());
  }

  @Test
  void api_bridge_scoped_principal_is_refused_elsewhere() {
    authenticateAs(new ApiBridgePrincipal("user-id", "token"));

    assertThrows(AccessDeniedException.class, () -> filterRequest("GET", "/whoami"));
    assertThrows(AccessDeniedException.class, () -> filterRequest("POST", "/token"));
    assertThrows(AccessDeniedException.class, () -> filterRequest("POST", "/geodata/geocode"));
  }

  @Test
  void api_bridge_scoped_principal_is_accepted_on_roof_analyser_records() throws Exception {
    var roofAnalyserFilter = new ApiBridgeScopeFilter(SecurityConf.apiBridgeEndpoints());
    authenticateAs(new ApiBridgePrincipal("user-id", "token"));

    for (var call :
        List.of(
            List.of("GET", "/users/user-id/accounts"),
            List.of("GET", "/users/user-id/accounts/account-id/accountHolders"),
            List.of("PUT", "/users/user-id/analysisProjects/project-key"),
            List.of("POST", "/address/autocomplete"),
            List.of("PUT", "/accountHolders/ah-id/prospects"),
            List.of("POST", "/accountHolders/ah-id/prospects/prospect-id/notifications"),
            List.of(
                "POST",
                "/accountHolders/ah-id/prospects/prospect-id/notifications/attachmentUploads"),
            List.of("GET", "/accounts/account-id/files/file-id/raw"),
            List.of("POST", "/accounts/account-id/files/file-id/raw"),
            List.of("GET", "/accounts/account-id/areaPictures/picture-id"),
            List.of("PUT", "/accounts/account-id/areaPictures/picture-id"),
            List.of("GET", "/accounts/account-id/areaPictures/picture-id/annotations/drafts"),
            List.of(
                "GET", "/accounts/account-id/areaPictures/picture-id/annotations/annotation-id"),
            List.of(
                "PUT", "/accounts/account-id/areaPictures/picture-id/annotations/annotation-id"),
            List.of("POST", "/accounts/account-id/annotations/exports"))) {
      assertNotNull(filterRequest(roofAnalyserFilter, call.get(0), call.get(1)).getRequest());
    }
    assertThrows(
        AccessDeniedException.class,
        () ->
            filterRequest(roofAnalyserFilter, "DELETE", "/accounts/account-id/files/file-id/raw"));
    assertThrows(
        AccessDeniedException.class, () -> filterRequest(roofAnalyserFilter, "GET", "/api/keys"));
  }

  @Test
  void cognito_principal_is_accepted_everywhere() throws Exception {
    var cognitoUser = User.builder().id("user-id").roles(List.of()).build();
    authenticateAs(new Principal(cognitoUser, "token"));

    assertNotNull(filterRequest("GET", "/whoami").getRequest());
    assertNotNull(filterRequest("POST", "/llm/toiture").getRequest());
  }
}
