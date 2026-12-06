package com.goodstore;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

// Slows down password guessing: after 10 wrong passwords for one account, that account waits 5 minutes.
// It is short on purpose: someone who knows an email can trigger it, so the real user is only locked out briefly.
// It lives in memory, so a restart clears it. That is enough for one server.
class LoginThrottle {
    private static final int MAX_FAILURES = 10;
    private static final Duration WINDOW = Duration.ofMinutes(5);
    private record Failures(int count, Instant first) {}
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    void check(String account) {
        Failures entry = failures.get(account);
        if (entry == null) return;
        if (entry.first().plus(WINDOW).isBefore(Instant.now())) { failures.remove(account, entry); return; }
        if (entry.count() >= MAX_FAILURES) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in attempts. Please wait 5 minutes and try again.");
    }

    void failed(String account) {
        Instant now = Instant.now();
        failures.compute(account, (key, entry) -> entry == null || entry.first().plus(WINDOW).isBefore(now) ? new Failures(1, now) : new Failures(entry.count() + 1, entry.first()));
        if (failures.size() > 10_000) failures.entrySet().removeIf(e -> e.getValue().first().plus(WINDOW).isBefore(now));
    }

    void succeeded(String account) { failures.remove(account); }
}
