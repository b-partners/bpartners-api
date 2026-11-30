package app.bpartners.api.service.wms.imageSource;

import static com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility.ANY;

import app.bpartners.api.model.AreaPictureMapLayer;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import java.io.Serializable;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

@JsonAutoDetect(fieldVisibility = ANY)
@Data
@Builder
@Slf4j
public class TileExtenderRequestBody implements Serializable {
  public static final String OPENSTREETMAP_SERVER_NAME = "openstreetmap";
  public static final String GEOSERVER_SERVER_NAME = "geoserver";
  public static final String GEOSERVER_IGN_NAME = "geoserver_ign";
  public static final String AIRBUS = "airbus";
  public static final int DEFAULT_MAX_IGN_AND_AIRBUS_ZOOM = 19;
  private int x;
  private int y;
  private int z;
  private String server;
  private String layer;
  private Double latitude;
  private Double longitude;
  private boolean isCropped;
  private int shiftNb;
  private boolean isOpaque;
  private ShiftDirection shiftDirection;

  public enum ShiftDirection {
    RIGHT_LEFT_SIDE,
    UP_DOWN_SIDE
  }

  private static String getSource(AreaPictureMapLayer areaPictureMapLayer) {
    return switch (areaPictureMapLayer.getSource()) {
      case OPENSTREETMAP -> OPENSTREETMAP_SERVER_NAME;
      case GEOSERVER -> GEOSERVER_SERVER_NAME;
      case GEOSERVER_IGN -> GEOSERVER_IGN_NAME;
      case AIRBUS -> AIRBUS;
    };
  }
}
