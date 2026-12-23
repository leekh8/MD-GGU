package com.mdggu.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class StatusController {

    private static final Logger log = LoggerFactory.getLogger(StatusController.class);

    private final DataSource dataSource;

    public StatusController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 살아 있나. 인증 없이 부른다(Render 헬스 체크 자리) */
    @GetMapping("/health")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok("OK");
    }

    /**
     * 관리자용 상태. 전에는 DB 상태를 "connected" 로 박아 두고 실제로 확인하지 않았다.
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> statusCheck() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("server", "running");
        status.put("database", checkDatabaseConnection());
        return ResponseEntity.ok(status);
    }

    private String checkDatabaseConnection() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2) ? "connected" : "unreachable";
        } catch (Exception e) {
            log.warn("Database check failed: {}", e.getClass().getSimpleName());
            return "unreachable";
        }
    }
}
