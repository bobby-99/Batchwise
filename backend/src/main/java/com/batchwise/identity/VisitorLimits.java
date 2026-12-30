package com.batchwise.identity;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class VisitorLimits {
    private final String proxy;
    private final HttpServletRequest request;
    private final Map<String,Integer> counts=new HashMap<>();
    private long window;

    VisitorLimits(@Value("${PROXY_SECRET:}") String proxy,HttpServletRequest request) {
        this.proxy=proxy;
        this.request=request;
    }

    synchronized void check(String action,int limit) {
        String address=request.getRemoteAddr();
        if(!proxy.isEmpty()) {
            String supplied=request.getHeader("X-Batchwise-Proxy");
            String visitor=request.getHeader("X-Batchwise-Visitor");
            boolean trusted=supplied!=null && MessageDigest.isEqual(proxy.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8)) && visitor!=null && visitor.matches("[0-9a-fA-F:.]{2,45}");
            if(trusted) address=visitor;
            else if(!action.equals("login")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        long now=System.nanoTime();
        if(window==0 || now-window>=60_000_000_000L) {
            window=now;
            counts.clear();
        }
        String key=action+"/"+address;
        if((counts.size()>=10000 && !counts.containsKey(key)) || counts.merge(key,1,Integer::sum)>limit)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }
}
