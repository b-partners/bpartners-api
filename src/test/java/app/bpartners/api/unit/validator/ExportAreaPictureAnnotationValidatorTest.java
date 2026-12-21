package app.bpartners.api.unit.validator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotation;
import app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotationInstance;
import app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotationMeasurement;
import app.bpartners.api.endpoint.rest.model.Point;
import app.bpartners.api.endpoint.rest.model.Polygon;
import app.bpartners.api.endpoint.rest.validator.ExportAreaPictureAnnotationValidator;
import app.bpartners.api.model.exception.BadRequestException;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ExportAreaPictureAnnotationValidatorTest {
  private final ExportAreaPictureAnnotationValidator subject =
      new ExportAreaPictureAnnotationValidator();

  private static ExportAreaPictureAnnotationInstance instance(int points, int measurements) {
    return new ExportAreaPictureAnnotationInstance()
        .polygon(
            new Polygon().points(IntStream.range(0, points).mapToObj(i -> new Point()).toList()))
        .measurements(
            IntStream.range(0, measurements)
                .mapToObj(i -> new ExportAreaPictureAnnotationMeasurement())
                .toList());
  }

  private static ExportAreaPictureAnnotation request(
      ExportAreaPictureAnnotationInstance... instances) {
    return new ExportAreaPictureAnnotation().annotations(List.of(instances));
  }

  @Test
  void one_measurement_per_edge_passes() {
    assertDoesNotThrow(() -> subject.accept(request(instance(4, 3), instance(3, 2))));
  }

  @Test
  void more_measurements_than_edges_pass() {
    assertDoesNotThrow(() -> subject.accept(request(instance(4, 4))));
  }

  @Test
  void no_annotation_passes() {
    assertDoesNotThrow(() -> subject.accept(request()));
  }

  @Test
  void missing_measurements_are_named_with_the_annotation_and_the_counts() {
    var exception =
        assertThrows(
            BadRequestException.class,
            () -> subject.accept(request(instance(4, 3), instance(4, 1))));

    assertEquals(
        "annotations[1] has a polygon of 4 points, so 3 edges that each need a measurement, but has"
            + " 1 measurements",
        exception.getMessage());
  }

  @Test
  void null_measurements_count_as_none() {
    var annotation = instance(3, 0).measurements(null);

    var exception =
        assertThrows(BadRequestException.class, () -> subject.accept(request(annotation)));

    assertEquals(
        "annotations[0] has a polygon of 3 points, so 2 edges that each need a measurement, but has"
            + " 0 measurements",
        exception.getMessage());
  }

  @Test
  void missing_polygon_points_are_refused() {
    var annotation = new ExportAreaPictureAnnotationInstance().polygon(new Polygon());

    var exception =
        assertThrows(BadRequestException.class, () -> subject.accept(request(annotation)));

    assertEquals("annotations[0].polygon.points is mandatory", exception.getMessage());
  }

  @Test
  void missing_polygon_is_refused() {
    var exception =
        assertThrows(
            BadRequestException.class,
            () -> subject.accept(request(new ExportAreaPictureAnnotationInstance())));

    assertEquals("annotations[0].polygon.points is mandatory", exception.getMessage());
  }

  @Test
  void missing_annotations_are_refused() {
    var exception =
        assertThrows(
            BadRequestException.class,
            () -> subject.accept(new ExportAreaPictureAnnotation().annotations(null)));

    assertEquals("annotations is mandatory", exception.getMessage());
  }

  @Test
  void null_request_is_refused() {
    assertThrows(BadRequestException.class, () -> subject.accept(null));
  }

  @Test
  void single_point_polygon_needs_no_measurement() {
    assertDoesNotThrow(() -> subject.accept(request(instance(1, 0))));
  }
}
