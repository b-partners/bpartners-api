package app.bpartners.api.service.geoserver;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Generates tokens compatible with nginx's secure_link module, which gates the access to the
 * geoserver. The digest is the one nginx computes from `$secure_link_expires$uri <secret>`. Same
 * algorithm as the one used by geodata-api.
 */
@Component
public class SecureLinkTokenGenerator {
  private final String secret;
  private final long ttlSeconds;

  public SecureLinkTokenGenerator(
      @Value("${geoserver.secure-link.secret}") String secret,
      @Value("${geoserver.secure-link.ttl-seconds:3600}") long ttlSeconds) {
    if (secret.isBlank()) {
      throw new IllegalArgumentException("geoserver.secure-link.secret must not be blank");
    }
    this.secret = secret;
    this.ttlSeconds = ttlSeconds;
  }

  public SecureLinkToken generate(String uri) {
    return generate(uri, Instant.now());
  }

  SecureLinkToken generate(String uri, Instant now) {
    long expires = now.getEpochSecond() + ttlSeconds;
    return new SecureLinkToken(hash(expires + uri + " " + secret), expires);
  }

  private static String hash(String raw) {
    try {
      var digest = MessageDigest.getInstance("MD5").digest(raw.getBytes(UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public record SecureLinkToken(String value, long expires) {}
}
