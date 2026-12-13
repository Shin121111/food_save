package com.goodstore;

import java.io.IOException;
import java.util.Locale;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Old App View bookmarks lead to the regular customer or shop-owner page.
@Component
public class PageAccessFilter extends OncePerRequestFilter {
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath().toLowerCase(Locale.ROOT);
        return !path.equals("/user/app") && !path.startsWith("/user/app/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String target = "owner".equals(request.getParameter("role"))
            ? "/Shop%20owner%20log%20in%20screen/food-reservation.html"
            : "/user/index.html";
        response.setHeader("Cache-Control", "no-store");
        response.sendRedirect(target);
    }
}
