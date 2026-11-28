package org.open4goods.agentrunner.controller;

import org.open4goods.agentrunner.dto.RunRequest;
import org.open4goods.agentrunner.dto.RunSubmitted;
import org.open4goods.agentrunner.dto.RunView;
import org.open4goods.agentrunner.service.RunService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;

/**
 * Asynchronous run API, authenticated by the shared bearer token (see {@code TokenAuthFilter}).
 */
@RestController
public class RunController {

    private final RunService service;

    /**
     * @param service run service
     */
    public RunController(RunService service) {
        this.service = service;
    }

    /**
     * Queues a run.
     *
     * @param request run request
     * @return 202 with the run id
     */
    @PostMapping("/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunSubmitted submit(@Valid @RequestBody RunRequest request) {
        return new RunSubmitted(service.submit(request));
    }

    /**
     * Reads a run.
     *
     * @param id run id
     * @return status, result, usage and cost; 404 when unknown or older than the result TTL
     */
    @GetMapping("/runs/{id}")
    public ResponseEntity<RunView> get(@PathVariable String id) {
        return service.find(id).map(ResponseEntity::ok)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown run"));
    }

    /**
     * Answers 400 without logging the rejected values: they may hold the prompt.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public void invalid() {
        // status only
    }

    /**
     * @return 429 when the queue is full
     */
    @ExceptionHandler(RunService.QueueFullException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public void queueFull() {
        // status only
    }
}
