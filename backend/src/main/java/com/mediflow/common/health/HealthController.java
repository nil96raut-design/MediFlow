package com.mediflow.common.health;

import com.mediflow.common.config.AppProperties;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final Environment environment;
    private final AppProperties appProperties;
    private final Clock clock;

    public HealthController(
            JdbcTemplate jdbcTemplate,
            Environment environment,
            AppProperties appProperties,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.environment = environment;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<HealthStatus>> checkHealth(HttpServletRequest request) {
        String dbStatus = "DOWN";
        try {
            Integer probe = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            if (probe != null && probe == 1) {
                dbStatus = "UP";
            }
        } catch (Exception ignored) {
            dbStatus = "DOWN";
        }

        String overall = "UP".equals(dbStatus) ? "UP" : "DEGRADED";
        List<String> activeProfiles = Arrays.asList(environment.getActiveProfiles());
        if (activeProfiles.isEmpty()) {
            activeProfiles = Arrays.asList(environment.getDefaultProfiles());
        }

        HealthStatus payload = new HealthStatus(
                "mediflow-ai",
                appProperties.app() != null ? appProperties.app().version() : "0.1.0-SNAPSHOT",
                overall,
                dbStatus,
                activeProfiles
        );

        HttpStatus httpStatus = "UP".equals(overall) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(httpStatus)
                .body(ApiResponse.ok(payload, RequestIdFilter.resolveRequestId(request), clock.instant()));
    }

    public record HealthStatus(
            String service,
            String version,
            String status,
            String database,
            List<String> profiles
    ) {}
}
