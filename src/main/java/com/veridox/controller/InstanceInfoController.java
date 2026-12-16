package com.veridox.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class InstanceInfoController {

    @Value("${EC2_INSTANCE_ID:local}")
    private String instanceId;

    @GetMapping("/instance-info")
    public Map<String, String> getInstanceInfo() {
        return Map.of("instanceId", instanceId);
    }
}
