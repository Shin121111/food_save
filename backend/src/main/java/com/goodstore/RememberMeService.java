package com.goodstore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RememberMeService {
    private static final Duration LIFETIME = Duration.ofDays(30);
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate db;

    public RememberMeService(JdbcTemplate db) { this.db = db; }

    private String cookieName(String role) { return role.equals("OWNER") ? "gs_owner_remember" : "gs_customer_remember"; }
    private String token(HttpServletRequest request, String role) {
        if (request.getCookies() != null) for (Cookie cookie : request.getCookies()) {
            if (cookieName(role).equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }
    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private void cookie(HttpServletRequest request, HttpServletResponse response, String role, String value, Duration age) {
        String host = request.getServerName();
        boolean local = host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]");
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(cookieName(role), value)
            .httpOnly(true).secure(request.isSecure() || !local).sameSite("Lax").path("/").maxAge(age).build().toString());
    }

    // Each browser and account type has its own token; only its hash is saved.
    public void setRemembered(HttpServletRequest request, HttpServletResponse response, String role, long id, boolean remember) {
        String oldToken = token(request, role);
        if (oldToken != null) db.update("DELETE FROM gs_remember_tokens WHERE token_hash=? AND role=?", hash(oldToken), role);
        db.update("DELETE FROM gs_remember_tokens WHERE expires_at<CURRENT_TIMESTAMP");
        if (!remember) { cookie(request, response, role, "", Duration.ZERO); return; }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String newToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.update("INSERT INTO gs_remember_tokens(token_hash,role,principal_id,expires_at) VALUES (?,?,?,DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 30 DAY))", hash(newToken), role, id);
        cookie(request, response, role, newToken, LIFETIME);
    }

    public void restore(HttpServletRequest request, String role) {
        String attribute = role.equals("OWNER") ? "shopId" : "customerId";
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(attribute) != null) return;
        String value = token(request, role);
        if (value == null || value.length() > 128) return;
        String sql = role.equals("OWNER")
            ? "SELECT t.principal_id FROM gs_remember_tokens t JOIN gs_shops s ON s.id=t.principal_id WHERE t.token_hash=? AND t.role=? AND t.expires_at>CURRENT_TIMESTAMP"
            : "SELECT t.principal_id FROM gs_remember_tokens t JOIN gs_customers c ON c.id=t.principal_id WHERE t.token_hash=? AND t.role=? AND t.expires_at>CURRENT_TIMESTAMP AND NOT EXISTS (SELECT 1 FROM gs_owners o WHERE o.email=c.email)";
        List<Long> ids = db.query(sql, (rs, row) -> rs.getLong(1), hash(value), role);
        if (!ids.isEmpty()) request.getSession(true).setAttribute(attribute, ids.get(0));
    }

    public void logout(HttpServletRequest request, HttpServletResponse response, String role) {
        String value = token(request, role);
        if (value != null) db.update("DELETE FROM gs_remember_tokens WHERE token_hash=? AND role=?", hash(value), role);
        cookie(request, response, role, "", Duration.ZERO);
    }
}
