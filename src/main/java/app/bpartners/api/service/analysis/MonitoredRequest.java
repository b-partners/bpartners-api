package app.bpartners.api.service.analysis;

import java.time.Instant;

/** A request made through the analysis API to geo-jobs, as the analysis API monitored it. */
public record MonitoredRequest(String method, String path, int status, Instant requestDatetime) {
  public boolean isSuccessful() {
    return status >= 200 && status < 300;
  }
}
