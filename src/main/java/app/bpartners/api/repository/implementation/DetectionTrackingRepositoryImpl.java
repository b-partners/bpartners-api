package app.bpartners.api.repository.implementation;

import app.bpartners.api.model.detection.DetectionTracking;
import app.bpartners.api.model.mapper.detection.DetectionTrackingMapper;
import app.bpartners.api.repository.DetectionTrackingRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.jpa.DetectionTrackingJpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DetectionTrackingRepositoryImpl implements DetectionTrackingRepository {
  private final DetectionTrackingJpaRepository jpaRepository;
  private final UserRepository userRepository;
  private final DetectionTrackingMapper mapper;

  @Override
  public Optional<DetectionTracking> findByDetectionIdentifier(String detectionIdentifier) {
    return jpaRepository
        .findByDetectionIdentifier(detectionIdentifier)
        .map(
            hDetectionTracking ->
                mapper.toDomain(
                    userRepository.getById(hDetectionTracking.getIdUser()), hDetectionTracking));
  }

  @Override
  public boolean existsByIdUserAndZoneIgnoreCase(String idUser, String zone) {
    return jpaRepository.existsByIdUserAndZoneIgnoreCase(idUser, zone);
  }

  @Override
  public boolean existsWithoutProjectByIdUserAndZoneIgnoreCase(String idUser, String zone) {
    return jpaRepository.existsWithoutProjectByIdUserAndZoneIgnoreCase(idUser, zone);
  }

  @Override
  public List<DetectionTracking> saveAll(List<DetectionTracking> detectionTracking) {
    var entities = detectionTracking.stream().map(mapper::toEntity).toList();
    return jpaRepository.saveAll(entities).stream()
        .map(saved -> mapper.toDomain(userRepository.getById(saved.getIdUser()), saved))
        .toList();
  }

  @Override
  public List<DetectionTracking> findAllByIdUserBetween(String idUser, Instant from, Instant to) {
    return jpaRepository.findAllByIdUserAndCreationDatetimeBetween(idUser, from, to).stream()
        .map(entity -> mapper.toDomain(userRepository.getById(entity.getIdUser()), entity))
        .toList();
  }

  @Override
  public List<DetectionTracking> findAllByIdUser(String idUser, String search, Pageable pageable) {
    return jpaRepository.findAllByIdUserAndSearch(idUser, search, pageable).stream()
        .map(entity -> mapper.toDomain(userRepository.getById(entity.getIdUser()), entity))
        .toList();
  }
}
