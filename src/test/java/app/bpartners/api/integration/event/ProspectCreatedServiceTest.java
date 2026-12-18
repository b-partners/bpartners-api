package app.bpartners.api.integration.event;

import static java.time.Instant.now;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import app.bpartners.api.endpoint.event.model.ProspectCreated;
import app.bpartners.api.file.bucket.BucketComponent;
import app.bpartners.api.model.AccountHolder;
import app.bpartners.api.model.prospect.Prospect;
import app.bpartners.api.repository.AccountHolderRepository;
import app.bpartners.api.service.aws.SesService;
import app.bpartners.api.service.event.ProspectCreatedService;
import app.bpartners.api.service.utils.TemplateResolverEngine;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.thymeleaf.context.Context;

class ProspectCreatedServiceTest {

  AccountHolderRepository accountHolderRepositoryMock = mock();
  SesService sesServiceMock = mock();
  TemplateResolverEngine templateResolverEngineMock = mock();
  BucketComponent bucketComponentMock = mock();

  ProspectCreatedService subject =
      new ProspectCreatedService(
          accountHolderRepositoryMock,
          sesServiceMock,
          templateResolverEngineMock,
          bucketComponentMock);

  @SneakyThrows
  @Test
  void trigger_mail_with_a_link_to_the_attachment() {
    var prospectMock = mock(Prospect.class);
    var attachmentFileKey = randomUUID().toString();
    var accountHolderId = randomUUID().toString();
    var prospectId = randomUUID().toString();
    var accountHolderMock = mock(AccountHolder.class);
    var accountHolderEmail = randomUUID() + "@birdia.fr";
    var otherConcernedEmail = randomUUID() + "@concerned.fr";
    var prospectName = "name " + randomUUID();
    var emailBody = randomUUID().toString();
    var attachmentUrl =
        URI.create("https://bucket.s3.amazonaws.com/report.pdf?signature=x").toURL();

    when(prospectMock.getIdHolderOwner()).thenReturn(accountHolderId);
    when(prospectMock.getId()).thenReturn(prospectId);
    when(prospectMock.getName()).thenReturn(prospectName);
    when(accountHolderRepositoryMock.findById(accountHolderId)).thenReturn(accountHolderMock);
    when(accountHolderMock.getEmail()).thenReturn(accountHolderEmail);
    when(accountHolderMock.getOtherConcernedEmail()).thenReturn(otherConcernedEmail);
    when(bucketComponentMock.presignLanding(
            String.format(
                "prospects/%s/notifications/attachments/%s", prospectId, attachmentFileKey),
            Duration.ofDays(7),
            true))
        .thenReturn(attachmentUrl);
    when(templateResolverEngineMock.parseTemplateResolver(
            eq("prospect_account_holder_notification"), any()))
        .thenReturn(emailBody);

    assertDoesNotThrow(
        () -> subject.accept(new ProspectCreated(prospectMock, attachmentFileKey, now())));

    var contextCaptor = ArgumentCaptor.forClass(Context.class);
    verify(templateResolverEngineMock)
        .parseTemplateResolver(eq("prospect_account_holder_notification"), contextCaptor.capture());
    assertEquals(attachmentUrl.toString(), contextCaptor.getValue().getVariable("attachmentUrl"));
    assertEquals(7L, contextCaptor.getValue().getVariable("attachmentLinkValidityDays"));
    verify(sesServiceMock)
        .sendEmail(
            eq(accountHolderEmail),
            eq(otherConcernedEmail),
            eq(
                "[BIRDIA] Notification - Un nouveau prospect \""
                    + prospectName
                    + " \" a besoin de vos services"),
            eq(emailBody),
            eq(List.of()),
            eq("contact@birdia.fr"));
    verify(bucketComponentMock, never()).download(any(), anyBoolean());
  }

  @SneakyThrows
  @Test
  void trigger_mail_without_attachment() {
    var prospectMock = mock(Prospect.class);
    var accountHolderId = randomUUID().toString();
    var prospectId = randomUUID().toString();
    var updatedAt = now();
    var accountHolderMock = mock(AccountHolder.class);
    var accountHolderEmail = randomUUID() + "@birdia.fr";
    var prospectName = "name " + randomUUID();
    var emailBody = randomUUID().toString();

    when(prospectMock.getIdHolderOwner()).thenReturn(accountHolderId);
    when(prospectMock.getId()).thenReturn(prospectId);
    when(prospectMock.getName()).thenReturn(prospectName);
    when(accountHolderRepositoryMock.findById(prospectMock.getIdHolderOwner()))
        .thenReturn(accountHolderMock);
    when(accountHolderMock.getEmail()).thenReturn(accountHolderEmail);
    when(accountHolderMock.getOtherConcernedEmail()).thenReturn(null);

    when(templateResolverEngineMock.parseTemplateResolver(
            eq("prospect_account_holder_notification"), any()))
        .thenReturn(emailBody);
    doNothing().when(sesServiceMock).sendEmail(any(), any(), any(), any(), any(), any());

    assertDoesNotThrow(() -> subject.accept(new ProspectCreated(prospectMock, null, updatedAt)));

    var contextCaptor = ArgumentCaptor.forClass(Context.class);
    verify(templateResolverEngineMock)
        .parseTemplateResolver(eq("prospect_account_holder_notification"), contextCaptor.capture());
    assertNull(contextCaptor.getValue().getVariable("attachmentUrl"));

    verify(sesServiceMock)
        .sendEmail(
            eq(accountHolderEmail),
            isNull(),
            eq(
                "[BIRDIA] Notification - Un nouveau prospect \""
                    + prospectName
                    + " \" a besoin de vos services"),
            eq(emailBody),
            eq(new ArrayList<>()),
            eq("contact@birdia.fr"));
  }

  @SneakyThrows
  @Test
  void trigger_mail_without_cc_when_other_concerned_email_is_null() {
    var prospectMock = mock(Prospect.class);
    var accountHolderMock = mock(AccountHolder.class);
    var accountHolderEmail = randomUUID() + "@birdia.fr";
    var prospectName = "name " + randomUUID();
    var emailBody = randomUUID().toString();

    when(prospectMock.getIdHolderOwner()).thenReturn(randomUUID().toString());
    when(prospectMock.getId()).thenReturn(randomUUID().toString());
    when(prospectMock.getName()).thenReturn(prospectName);
    when(accountHolderRepositoryMock.findById(prospectMock.getIdHolderOwner()))
        .thenReturn(accountHolderMock);
    when(accountHolderMock.getEmail()).thenReturn(accountHolderEmail);
    when(accountHolderMock.getOtherConcernedEmail()).thenReturn(null);
    when(templateResolverEngineMock.parseTemplateResolver(
            eq("prospect_account_holder_notification"), any()))
        .thenReturn(emailBody);

    assertDoesNotThrow(() -> subject.accept(new ProspectCreated(prospectMock, null, now())));

    verify(sesServiceMock)
        .sendEmail(
            eq(accountHolderEmail),
            isNull(),
            any(),
            eq(emailBody),
            eq(new ArrayList<>()),
            eq("contact@birdia.fr"));
    verifyNoMoreInteractions(sesServiceMock);
  }
}
