package app.bpartners.api.endpoint.rest.controller;

import app.bpartners.api.endpoint.event.EventProducer;
import app.bpartners.api.endpoint.event.model.AllAnalysisApiKeyCheckTriggered;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AnalysisApiKeyCheckController {
  private final EventProducer<AllAnalysisApiKeyCheckTriggered> eventProducer;

  @PostMapping("/analysisApiKeyCheckTrigger")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void triggerAnalysisApiKeyCheck() {
    eventProducer.accept(List.of(new AllAnalysisApiKeyCheckTriggered()));
  }
}
