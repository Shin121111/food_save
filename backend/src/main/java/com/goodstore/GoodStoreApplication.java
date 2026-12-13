package com.goodstore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.view.RedirectView;

@SpringBootApplication
@RestController
public class GoodStoreApplication {
    public static void main(String[] args) {
        SpringApplication.run(GoodStoreApplication.class, args);
    }

    private final JdbcTemplate db;
    public GoodStoreApplication(JdbcTemplate db) { this.db = db; }

    // Healthy only when the database answers too, so Railway and start scripts see a real problem.
    @GetMapping("/api/health")
    public ResponseEntity<String> health() {
        try { db.queryForObject("SELECT 1", Integer.class); return ResponseEntity.ok("Good Store server is running"); }
        catch (RuntimeException e) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("Database is not available"); }
    }

    @GetMapping("/")
    public RedirectView home() { return new RedirectView("/user/index.html?v=customer-login"); }
}
