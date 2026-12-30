package com.batchwise.messaging;

import com.batchwise.identity.Tenants;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
record Inbox(Tenants tenants,JdbcTemplate db) {
    @GetMapping("/notifications")
    List<Map<String,Object>> list(@RequestParam(defaultValue="0") @Min(0) int page,
                                  @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return tenants.run(a -> db.queryForList("""
            select event_id,kind,subject,created from notification where org_id=?
            order by created desc,event_id limit ? offset ?
            """,a.org(),size,(long)page*size));
    }
}
