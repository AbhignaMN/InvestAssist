package com.investassist.controller;

import com.investassist.model.AskModels.AskRequest;
import com.investassist.model.AskModels.AskResponse;
import com.investassist.service.AssistantService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ask")
public class AskController {

    private final AssistantService assistantService;

    public AskController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping
    public ResponseEntity<?> ask(@RequestBody(required = false) AskRequest request) {
        if (request == null || request.question() == null || request.question().isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Please enter a question."));
        }

        AskResponse response = assistantService.ask(request.question().trim());
        return ResponseEntity.ok(response);
    }
}
