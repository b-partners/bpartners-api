package app.bpartners.api.service.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ApiKeyHasherTest {
  @Test
  void the_key_is_hashed_in_sha256_hex() {
    assertEquals(
        "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
        new ApiKeyHasher().sha256Hex("test"));
  }
}
