package com.batchwise;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Integer.MIN_VALUE)
class Correlation extends OncePerRequestFilter {
    private static final Logger LOG=LoggerFactory.getLogger(Correlation.class);

    @Override
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException, ServletException {
        String id=req.getHeader("X-Correlation-ID");
        if(id==null || !id.matches("[A-Za-z0-9._-]{1,64}")) id=UUID.randomUUID().toString();
        res.setHeader("X-Correlation-ID",id);
        try(var ignored=MDC.putCloseable("correlation",id)) {
            try { chain.doFilter(req,res); }
            finally { LOG.info("correlation={} method={} status={}",id,req.getMethod(),res.getStatus()); }
        }
    }
}
