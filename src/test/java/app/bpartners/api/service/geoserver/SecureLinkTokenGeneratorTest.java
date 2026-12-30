package app.bpartners.api.service.geoserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SecureLinkTokenGeneratorTest {
  @Test
  void token_is_the_one_expected_by_nginx() {
    var subject = new SecureLinkTokenGenerator("secretMock", 3600);

    var actual = subject.generate("/geoserver/cite/wms", Instant.ofEpochSecond(1_800_000_000L));

    // printf '%s' '1800003600/geoserver/cite/wms secretMock' | openssl md5 -binary
    //   | openssl base64 | tr +/ -_ | tr -d =
    assertEquals("rL-rn-il5KauvYZI1aHgkg", actual.value());
    assertEquals(1_800_003_600L, actual.expires());
  }

  @Test
  void blank_secret_is_rejected() {
    assertThrows(IllegalArgumentException.class, () -> new SecureLinkTokenGenerator(" ", 3600));
  }
}
