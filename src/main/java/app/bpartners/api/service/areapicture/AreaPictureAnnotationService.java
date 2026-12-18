package app.bpartners.api.service.areapicture;

import static app.bpartners.api.endpoint.rest.model.FileType.ATTACHMENT;
import static java.util.UUID.randomUUID;
import static org.apache.commons.lang3.StringUtils.containsIgnoreCase;

import app.bpartners.api.endpoint.rest.model.PreSignedURL;
import app.bpartners.api.file.FileWriter;
import app.bpartners.api.mail.Email;
import app.bpartners.api.mail.Mailer;
import app.bpartners.api.model.AreaPicture;
import app.bpartners.api.model.AreaPictureAnnotation;
import app.bpartners.api.model.BoundedPageSize;
import app.bpartners.api.model.PageFromOne;
import app.bpartners.api.model.User;
import app.bpartners.api.model.exception.NotFoundException;
import app.bpartners.api.model.prospect.Prospect;
import app.bpartners.api.repository.AccountHolderRepository;
import app.bpartners.api.repository.AreaPictureAnnotationRepository;
import app.bpartners.api.repository.ProspectRepository;
import app.bpartners.api.repository.UserRepository;
import app.bpartners.api.repository.model.AreaPictureAnnotationCriteria;
import app.bpartners.api.service.annotation.AnnotationReportService;
import app.bpartners.api.service.annotation.model.export.ExportAreaPictureAnnotation;
import app.bpartners.api.service.aws.S3Service;
import app.bpartners.api.service.utils.TemplateResolverEngine;
import jakarta.mail.internet.InternetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;

@Slf4j
@Service
@AllArgsConstructor
public class AreaPictureAnnotationService {
  private static final String PDF_EXTENSION = ".pdf";
  private static final int ONE_HOUR_IN_SECONDS = 3600;
  private static final Duration EMAILED_LINK_VALIDITY = Duration.ofDays(7);
  private static final String EMAIL_TEMPLATE = "export-area-picture-annotations-mail-success";

  private final FileWriter fileWriter;
  private final S3Service s3Service;
  private final AreaPictureAnnotationRepository repository;
  private final AnnotationReportService annotationReportService;
  private final UserRepository userRepository;
  private final AreaPictureService areaPictureService;
  private final ProspectRepository prospectRepository;
  private final AccountHolderRepository accountHolderRepository;
  private final Mailer mailer;
  private final TemplateResolverEngine templateResolverEngine;

  public AreaPictureAnnotation save(AreaPictureAnnotation areaPictureAnnotation) {
    var areaPictureId = areaPictureAnnotation.getIdAreaPicture();
    if (!areaPictureService.exists(areaPictureId)) {
      throw new NotFoundException("AreaPicture.Id = " + areaPictureId + " not found");
    }
    return repository.save(areaPictureAnnotation);
  }

  private List<AreaPictureAnnotation> findAllBy(
      String idUser,
      String idAreaPicture,
      Boolean isDraft,
      PageFromOne page,
      BoundedPageSize pageSize) {
    return repository.findAllBy(
        idUser,
        idAreaPicture,
        isDraft,
        PageRequest.of(
            page.getValue() - 1,
            pageSize.getValue(),
            Sort.by(Sort.Order.desc("creationDatetime"))));
  }

  public AreaPictureAnnotation findBy(String idUser, String idAreaPicture, String id) {
    return repository
        .findBy(idUser, idAreaPicture, id)
        .orElseThrow(() -> new NotFoundException("AreaPictureAnnotation.Id = " + id + "not found"));
  }

  public List<AreaPictureAnnotation> findAllCompleted(
      String idUser, String idAreaPicture, PageFromOne page, BoundedPageSize pageSize) {
    final var isDraft = false;
    return findAllBy(idUser, idAreaPicture, isDraft, page, pageSize);
  }

  public List<AreaPictureAnnotation> findAllByCriteria(
      String idUser,
      String idAreaPicture,
      String prospectName,
      String address,
      Instant creationFrom,
      Instant creationTo,
      PageFromOne page,
      BoundedPageSize pageSize) {
    if (prospectName != null || address != null) {
      var areaPicture = areaPictureService.findBy(idUser, idAreaPicture);
      if (address != null && !containsIgnoreCase(areaPicture.getAddress(), address)) {
        return List.of();
      }
      if (prospectName != null) {
        var idProspect = areaPicture.getIdProspect();
        if (idProspect == null
            || !containsIgnoreCase(
                prospectRepository.getById(idProspect).getName(), prospectName)) {
          return List.of();
        }
      }
    }
    return repository.findAllByCriteria(
        AreaPictureAnnotationCriteria.builder()
            .idUser(idUser)
            .idAreaPicture(idAreaPicture)
            .isDraft(true)
            .creationFrom(creationFrom)
            .creationTo(creationTo)
            .page(page.getValue() - 1)
            .pageSize(pageSize.getValue())
            .build());
  }

  public List<AreaPictureAnnotation> findAllDraftByAccountId(
      String idUser,
      String prospectName,
      String address,
      Instant creationFrom,
      Instant creationTo,
      PageFromOne page,
      BoundedPageSize pageSize) {
    List<String> idAreaPictureIds = null;
    if (prospectName != null || address != null) {
      var areaPictures =
          address != null
              ? areaPictureService.findAllByAddress(idUser, address)
              : areaPictureService.findAllByIdUser(idUser);
      if (prospectName != null) {
        var idProspects =
            areaPictures.stream().map(AreaPicture::getIdProspect).filter(Objects::nonNull).toList();
        var matchingIdProspects =
            prospectRepository.findAllByIds(idProspects).stream()
                .filter(prospect -> containsIgnoreCase(prospect.getName(), prospectName))
                .map(Prospect::getId)
                .collect(Collectors.toSet());
        idAreaPictureIds =
            areaPictures.stream()
                .filter(
                    areaPicture ->
                        areaPicture.getIdProspect() != null
                            && matchingIdProspects.contains(areaPicture.getIdProspect()))
                .map(AreaPicture::getId)
                .toList();
      } else {
        idAreaPictureIds = areaPictures.stream().map(AreaPicture::getId).toList();
      }
      if (idAreaPictureIds.isEmpty()) {
        return List.of();
      }
    }
    return repository.findAllByCriteria(
        AreaPictureAnnotationCriteria.builder()
            .idUser(idUser)
            .idAreaPictureIds(idAreaPictureIds)
            .isDraft(true)
            .creationFrom(creationFrom)
            .creationTo(creationTo)
            .page(page.getValue() - 1)
            .pageSize(pageSize.getValue())
            .build());
  }

  public PreSignedURL exportAreaPictureAnnotationToPdf(
      String userId, ExportAreaPictureAnnotation annotation, byte[] globalImage3D) {
    try {
      var user = userRepository.getById(userId);
      var generatedPDF = annotationReportService.process(user, annotation, globalImage3D);

      var fileToUpload = fileWriter.apply(generatedPDF, null);
      var fileId = "Rapport_d_analyse_" + randomUUID() + PDF_EXTENSION;

      s3Service.uploadFile(ATTACHMENT, fileId, userId, fileToUpload);
      var fileUrl = s3Service.presignURL(ATTACHMENT, fileId, userId, (long) ONE_HOUR_IN_SECONDS);
      emailReport(user, fileId, annotation.getAddress());

      return new PreSignedURL()
          .value(fileUrl)
          .expirationDelay(ONE_HOUR_IN_SECONDS)
          .updatedAt(Instant.now());
    } catch (Exception e) {
      log.error(e.getMessage());
      throw new RuntimeException(e.getMessage());
    }
  }

  // The export succeeds even if the email fails: the PDF link is also returned to the caller
  private void emailReport(User user, String fileId, String address) {
    try {
      var holder = accountHolderRepository.findAllByUserId(user.getId()).stream().findFirst();
      var recipient = holder.map(h -> h.getEmail()).orElse(user.getEmail());
      var cc = holder.map(h -> h.getOtherConcernedEmail()).orElse(null);
      var fileUrl =
          s3Service.presignURL(ATTACHMENT, fileId, user.getId(), EMAILED_LINK_VALIDITY.toSeconds());
      var context = new Context();
      context.setVariable("address", address);
      context.setVariable("fileUrl", fileUrl);
      mailer.accept(
          new Email(
              new InternetAddress(recipient),
              cc == null || cc.isBlank() ? List.of() : List.of(InternetAddress.parse(cc)),
              List.of(),
              "Rapport d'analyse de l'adresse " + address,
              templateResolverEngine.parseTemplateResolver(EMAIL_TEMPLATE, context),
              List.of()));
    } catch (Exception e) {
      log.error("Analysis report email not sent for user(id={})", user.getId(), e);
    }
  }
}
