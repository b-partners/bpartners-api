package app.bpartners.api.endpoint.rest.validator;

import app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotation;
import app.bpartners.api.endpoint.rest.model.Polygon;
import app.bpartners.api.model.exception.BadRequestException;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;

@Component
public class ExportAreaPictureAnnotationValidator implements Consumer<ExportAreaPictureAnnotation> {
  @Override
  public void accept(ExportAreaPictureAnnotation request) {
    if (request == null || request.getAnnotations() == null) {
      throw new BadRequestException("annotations is mandatory");
    }
    var annotations = request.getAnnotations();
    for (int index = 0; index < annotations.size(); index++) {
      var annotation = annotations.get(index);
      var points =
          Optional.ofNullable(annotation.getPolygon()).map(Polygon::getPoints).orElse(null);
      if (points == null) {
        throw new BadRequestException("annotations[" + index + "].polygon.points is mandatory");
      }
      var edges = Math.max(points.size() - 1, 0);
      var measurements =
          Optional.ofNullable(annotation.getMeasurements()).map(List::size).orElse(0);
      if (measurements < edges) {
        throw new BadRequestException(
            "annotations["
                + index
                + "] has a polygon of "
                + points.size()
                + " points, so "
                + edges
                + " edges that each need a measurement, but has "
                + measurements
                + " measurements");
      }
    }
  }
}
