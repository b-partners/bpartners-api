package app.bpartners.api.endpoint.rest.validator;

import app.bpartners.api.endpoint.rest.model.ExportAreaPictureAnnotation;
import app.bpartners.api.model.exception.BadRequestException;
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
      var points = annotation.getPolygon() == null ? null : annotation.getPolygon().getPoints();
      if (points == null) {
        throw new BadRequestException("annotations[" + index + "].polygon.points is mandatory");
      }
      var edges = Math.max(points.size() - 1, 0);
      var measurements =
          annotation.getMeasurements() == null ? 0 : annotation.getMeasurements().size();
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
