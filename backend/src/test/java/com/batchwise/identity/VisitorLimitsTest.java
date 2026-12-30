package com.batchwise.identity;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class VisitorLimitsTest {
    @Test void onlyVerifiedProxyCanSelectBucket() {
        var req=new MockHttpServletRequest();
        var limits=new VisitorLimits("test-only",req);
        req.addHeader("X-Forwarded-For","192.0.2.1");
        req.addHeader("X-Batchwise-Visitor","192.0.2.1");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->limits.check("demo",1)).getStatusCode().value());
        req.addHeader("X-Batchwise-Proxy","test-only");
        limits.check("demo",1);
        assertEquals(429,assertThrows(ResponseStatusException.class,()->limits.check("demo",1)).getStatusCode().value());
        req.removeHeader("X-Batchwise-Visitor");
        req.addHeader("X-Batchwise-Visitor","192.0.2.2");
        limits.check("demo",1);
    }
}
