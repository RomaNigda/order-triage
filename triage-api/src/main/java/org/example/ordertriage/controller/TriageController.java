package org.example.ordertriage.controller;

import org.example.ordertriage.dto.TriageRequest;
import org.example.ordertriage.dto.TriageResponse;
import org.example.ordertriage.service.TriageService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;

@RestController
public class TriageController {

    private final TriageService service;

    TriageController(TriageService service) {
        this.service = service;
    }

    @PostMapping(path = "/triage", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    TriageResponse triage(@RequestBody JsonNode body) {
        return service.triage(TriageRequest.fromJson(body));
    }
}
