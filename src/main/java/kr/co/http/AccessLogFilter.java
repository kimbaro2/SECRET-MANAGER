package kr.co.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AccessLogFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        CallContext context = CallContext.fromHeader(request.getHeader(CallContext.HEADER), request.getRemoteAddr());
        String method = request.getMethod();
        String path = request.getRequestURI();
        context.setOnVault(() -> HttpTrace.info(
                HttpTrace.ACCESS_LOGGER,
                context,
                HttpTrace.clientReceivedLine(method, path, context.clientIp())
        ));
        request.setAttribute(CallContext.ATTRIBUTE, context);
        response.setHeader(CallContext.HEADER, context.requestId());
        try {
            chain.doFilter(request, response);
        } finally {
            long elapsed = (System.nanoTime() - started) / 1_000_000;
            int statusCode = response.getStatus();
            String status = statusCode == 0 ? "-" : Integer.toString(statusCode);
            HttpTrace.info(
                    HttpTrace.ACCESS_LOGGER,
                    context,
                    HttpTrace.clientLine(method, path, context.clientIp(), status, elapsed)
            );
        }
    }
}
