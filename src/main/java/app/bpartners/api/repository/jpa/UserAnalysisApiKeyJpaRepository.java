package app.bpartners.api.repository.jpa;

import app.bpartners.api.repository.jpa.model.HUserAnalysisApiKey;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserAnalysisApiKeyJpaRepository
    extends JpaRepository<HUserAnalysisApiKey, String> {
  List<HUserAnalysisApiKey> findAllByUserId(String userId);

  List<HUserAnalysisApiKey> getByApiKey(String apiKey);

  @Query(
      "select distinct k.userId from HUserAnalysisApiKey k where k.enabled = true order by"
          + " k.userId")
  List<String> findEnabledUserIds();
}
