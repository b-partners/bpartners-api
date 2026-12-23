package app.bpartners.api.unit.service;

import static app.bpartners.api.service.annotation.factory.ExportAnnotationContextFactoryTest.export3DPan;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import app.bpartners.api.endpoint.rest.mapper.detection.AreaPictureAnnotationConfRestMapper;
import app.bpartners.api.model.AccountHolder;
import app.bpartners.api.model.User;
import app.bpartners.api.service.annotation.AnnotationReportPdfRenderer;
import app.bpartners.api.service.annotation.AnnotationReportService;
import app.bpartners.api.service.annotation.ExportAreaPictureAnnotationImage3DGenerator;
import app.bpartners.api.service.annotation.ExportAreaPictureAnnotationImageGenerator;
import app.bpartners.api.service.annotation.ImageCompressor;
import app.bpartners.api.service.annotation.ImageDownloader;
import app.bpartners.api.service.annotation.factory.ExportAnnotationContextFactory;
import app.bpartners.api.service.annotation.factory.TestContextFactories;
import app.bpartners.api.service.annotation.model.RenderedImages;
import app.bpartners.api.service.annotation.model.export.ExportAreaPictureAnnotation;
import app.bpartners.api.service.annotation.model.export.ExportAreaPictureAnnotation3D;
import app.bpartners.api.service.file.FileService;
import app.bpartners.api.service.utils.TemplateResolverEngine;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.thymeleaf.context.Context;

class ExportAreaPictureAnnotationPdfContentTest {
  private final TemplateResolverEngine templateResolverEngine = new TemplateResolverEngine();
  private final FileService fileService = mock();
  private final ExportAnnotationContextFactory contextFactory =
      TestContextFactories.contextFactory(fileService);

  @BeforeEach
  void setup() {
    when(fileService.downloadFile(any(), any(), any())).thenReturn(null);
  }

  @Test
  void html_should_contain_3d_pans_information() {
    ExportAreaPictureAnnotation annotation =
        new ExportAreaPictureAnnotation()
            .setAddress("123 Test Street")
            .setThreeD(
                new ExportAreaPictureAnnotation3D()
                    .setPans(
                        List.of(
                            export3DPan("Pan Est", "25m²", "Bon état", 50, 50, 150, 150),
                            export3DPan("Pan Ouest", "22m²", "À rénover", 200, 50, 300, 150))));

    RenderedImages annotationImages = new RenderedImages("main", List.of());
    RenderedImages annotation3DImages =
        new RenderedImages("main3d", List.of("pan1_img", "pan2_img"));

    Context context =
        contextFactory.createContext(
            user(), "logo", annotation, annotationImages, annotation3DImages);

    String html =
        templateResolverEngine
            .getTemplateEngine()
            .process("export-area-picture-annotations", context);

    assertNotNull(html);
    assertTrue(html.contains("Informations détaillées sur les pans du bâtiment"));
    assertTrue(html.contains("Pan Est"));
    assertTrue(html.contains("25m²"));
    assertTrue(html.contains("Bon état"));
    assertTrue(html.contains("Pan Ouest"));
    assertTrue(html.contains("22m²"));
    assertTrue(html.contains("À rénover"));

    // Check for images
    assertTrue(html.contains("data:image/jpeg;base64,main3d"));
    assertTrue(html.contains("data:image/jpeg;base64,pan1_img"));
    assertTrue(html.contains("data:image/jpeg;base64,pan2_img"));
  }

  @Test
  void html_should_keep_3d_pages_without_global_3d_image() {
    var renderer = mock(AnnotationReportPdfRenderer.class);
    var service =
        new AnnotationReportService(
            renderer,
            mock(ExportAreaPictureAnnotationImageGenerator.class),
            new ExportAreaPictureAnnotationImage3DGenerator(),
            fileService,
            new ImageCompressor(),
            new ImageDownloader());
    ExportAreaPictureAnnotation annotation =
        new ExportAreaPictureAnnotation()
            .setAddress("123 Test Street")
            .setAnnotations(List.of())
            .setConf(
                new AreaPictureAnnotationConfRestMapper()
                    .toDomain(
                        new app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotationConf()
                            .showTitlePage(false)
                            .showAnnotationPages(false)))
            .setThreeD(
                new ExportAreaPictureAnnotation3D()
                    .setPans(
                        List.of(export3DPan("Pan Est", "25m²", "Bon état", 50, 50, 150, 150))));
    var annotation3DImages = ArgumentCaptor.forClass(RenderedImages.class);

    service.process(user(), annotation, null);

    verify(renderer).apply(any(), any(), any(), any(), annotation3DImages.capture());
    String html =
        templateResolverEngine
            .getTemplateEngine()
            .process(
                "export-area-picture-annotations",
                contextFactory.createContext(
                    user(),
                    "logo",
                    annotation,
                    new RenderedImages(null, List.of()),
                    annotation3DImages.getValue()));
    assertTrue(html.contains("Informations détaillées sur les pans du bâtiment"));
    assertTrue(html.contains("Pan Est"));
    assertFalse(html.contains("alt=\"annotation-3d\""));
  }

  @Test
  void html_should_contain_llm_analysis() {
    ExportAreaPictureAnnotation annotation =
        new ExportAreaPictureAnnotation()
            .setAddress("123 Test Street")
            .setLlm("<h2>Analyse LLM</h2><p>Test content with emoji 🛠️</p>");

    Context context =
        contextFactory.createContext(
            user(), "logo", annotation, new RenderedImages("main", List.of()), null);

    String html =
        templateResolverEngine
            .getTemplateEngine()
            .process("export-area-picture-annotations", context);

    assertNotNull(html);
    assertTrue(html.contains("Analyse LLM"));
    assertTrue(html.contains("Test content with emoji"));
  }

  app.bpartners.api.model.User user() {
    return User.builder()
        .id("userId")
        .firstName("User")
        .lastName("Name")
        .mobilePhoneNumber("0000000000")
        .email("user@mail.com")
        .logoFileId("logoFileId")
        .accountHolders(
            List.of(AccountHolder.builder().website("https://fancywebsite.com").build()))
        .build();
  }
}
