package com.examtracker.security;

import com.examtracker.admin.AdminMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
final class SessionGuard extends OncePerRequestFilter {
    private final AdminMapper admins;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AdminPrincipal principal) {
            // Check the persisted version on each request, including after a separate CLI password reset.
            var current = admins.selectById(principal.id());
            if (current == null || !current.isEnabled() || current.getVersion() != principal.version()) {
                var session = request.getSession(false);
                if (session != null) session.invalidate();
                SecurityContextHolder.clearContext();
                response.setStatus(401);
                return;
            }
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (current.isMustChangePassword() && !path.startsWith("/api/v1/auth/")) {
                response.setStatus(403);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
