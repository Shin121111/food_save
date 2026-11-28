package com.goodstore;

import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RememberMeFilter extends OncePerRequestFilter {
    private final RememberMeService rememberMe;
    public RememberMeFilter(RememberMeService rememberMe) { this.rememberMe = rememberMe; }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) { return !request.getRequestURI().startsWith("/api/"); }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        rememberMe.restore(request, "OWNER");
        rememberMe.restore(request, "CUSTOMER");
        chain.doFilter(request, response);
    }
}
