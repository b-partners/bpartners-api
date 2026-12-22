package app.bpartners.api.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import lombok.*;

@Getter
@Setter
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
@ToString
public class UserAnalysisApiKey {
  private String id;
  @JsonIgnore @ToString.Exclude @EqualsAndHashCode.Exclude private User user;
  private Instant creationDatetime;
  private Instant expirationDatetime;
  @ToString.Exclude private String apiKey;
  private boolean enabled;
  private Instant usageSyncedDatetime;
}
