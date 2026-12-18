package app.bpartners.api.service.event;

import app.bpartners.api.endpoint.event.model.ProspectCreated;
import app.bpartners.api.file.bucket.BucketComponent;
import app.bpartners.api.model.*;
import app.bpartners.api.model.prospect.Prospect;
import app.bpartners.api.repository.AccountHolderRepository;
import app.bpartners.api.service.aws.SesService;
import app.bpartners.api.service.utils.TemplateResolverEngine;
import java.net.URL;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import lombok.AllArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;

@Service
@AllArgsConstructor
@Slf4j
public class ProspectCreatedService implements Consumer<ProspectCreated> {
  // SES rejects emails over 10 MB, which an analysis PDF can exceed: it is linked, not attached
  private static final Duration ATTACHMENT_LINK_VALIDITY = Duration.ofDays(7);
  private final AccountHolderRepository holderRepository;
  private final SesService sesService;
  private final TemplateResolverEngine templateResolverEngine;
  private final BucketComponent bucketComponent;

  @SneakyThrows
  @Override
  public void accept(ProspectCreated prospectUpdated) {
    Prospect prospect = prospectUpdated.getProspect();
    AccountHolder accountHolder = holderRepository.findById(prospect.getIdHolderOwner());
    var attachmentFileKey = prospectUpdated.getAttachmentFileKey();
    URL attachmentUrl = null;
    if (attachmentFileKey != null) {
      var bucketKey =
          String.format(
              "prospects/%s/notifications/attachments/%s", prospect.getId(), attachmentFileKey);
      attachmentUrl = bucketComponent.presignLanding(bucketKey, ATTACHMENT_LINK_VALIDITY, true);
    }
    String recipient = accountHolder.getEmail();
    String cc = accountHolder.getOtherConcernedEmail();
    String subject =
        "[BIRDIA] Notification - Un nouveau prospect \""
            + prospect.getName()
            + " \" a besoin de vos services";
    String invisibleRecipient = "contact@birdia.fr";
    String body = customHtmlBody(prospect, attachmentUrl);

    log.info("Created prospect notified for accountHolder(id={})", accountHolder.getId());

    sesService.sendEmail(recipient, cc, subject, body, List.of(), invisibleRecipient);
  }

  private String customHtmlBody(Prospect prospect, URL attachmentUrl) {
    Context context = new Context();
    context.setVariable("prospect", prospect);
    context.setVariable("attachmentUrl", attachmentUrl == null ? null : attachmentUrl.toString());
    context.setVariable("attachmentLinkValidityDays", ATTACHMENT_LINK_VALIDITY.toDays());
    return templateResolverEngine.parseTemplateResolver(
        "prospect_account_holder_notification", context);
  }
}
