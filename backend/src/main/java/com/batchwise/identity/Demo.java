package com.batchwise.identity;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
record Demo(Tenants tenants,Auth auth,JdbcTemplate db) {
    @PostMapping("/demo/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset() {
        tenants.run(a -> {
            if(!Boolean.TRUE.equals(db.queryForObject("select is_demo()",Boolean.class)))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            auth.allowDemo();
            return db.queryForObject("select reset_demo()",Object.class);
        });
    }
}
