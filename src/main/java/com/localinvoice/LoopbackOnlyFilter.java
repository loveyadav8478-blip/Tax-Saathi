package com.localinvoice;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The app has no login, so a website open in the same browser must not be able to use it.
 * Only requests addressed to this machine, from a page served by this machine, get through.
 */
@Component
class LoopbackOnlyFilter extends OncePerRequestFilter {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        boolean localHost = LOOPBACK_HOSTS.contains(request.getServerName());
        boolean localOrigin = origin == null || isLoopback(origin);
        if (localHost && localOrigin) {
            // Another site must not show this app in a frame and trick someone into approving.
            response.setHeader("Content-Security-Policy", "frame-ancestors 'self'");
            chain.doFilter(request, response);
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }

    private static boolean isLoopback(String origin) {
        try {
            String host = URI.create(origin).getHost();
            return host != null && LOOPBACK_HOSTS.contains(host);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
