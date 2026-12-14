package com.annosoft.server.infrastructure.health.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import com.annosoft.server.infrastructure.health.vo.HealthVO;

@RestController
public class HealthController {

    @GetMapping("/health")
    public HealthVO health() {
        return new HealthVO("UP", "anno-server", LocalDateTime.now().toString());
    }
}
