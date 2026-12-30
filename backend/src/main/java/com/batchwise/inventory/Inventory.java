package com.batchwise.inventory;

import com.batchwise.identity.Tenants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
class Inventory {
    private final Tenants tenants;
    private final JdbcTemplate db;

    Inventory(Tenants tenants, JdbcTemplate db) {
        this.tenants=tenants;
        this.db=db;
    }

    record Receipt(@NotNull UUID productId,@NotBlank @Size(max=80) String number,
                   @NotNull LocalDate expiry,@Positive long units) {}
    enum Status { ACTIVE, QUARANTINED, RECALLED }

    @GetMapping("/me")
    Tenants.Actor me() { return tenants.run(a -> a); }

    @GetMapping({"/products","/distributors","/batches"})
    List<Map<String,Object>> list(jakarta.servlet.http.HttpServletRequest request,
            @RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return tenants.run(a -> switch(request.getServletPath()) {
            case "/products" -> db.queryForList("select * from product order by id limit ? offset ?",size,(long)page*size);
            case "/distributors" -> db.queryForList("select * from distributors order by id limit ? offset ?",size,(long)page*size);
            default -> db.queryForList("""
                select id,source_batch_id,product_id,number,expiry::text,status,on_hand,reserved from batch
                where owner_id=? order by product_id,expiry,id limit ? offset ?
                """,a.org(),size,(long)page*size);
        });
    }

    @PostMapping("/batches")
    Map<String,UUID> receive(@Valid @RequestBody Receipt receipt) {
        return tenants.run(a -> {
            a.require("SELLER");
            UUID id=UUID.randomUUID();
            db.queryForObject("select receive(?,?,?,?,?)",Object.class,id,receipt.productId,
                receipt.number,receipt.expiry,receipt.units);
            return Map.of("id",id);
        });
    }

    @PostMapping("/batches/{id}/{status}")
    Map<String,UUID> mark(@PathVariable UUID id,@PathVariable Status status) {
        return tenants.run(a -> {
            a.require("SELLER");
            db.queryForObject("select mark(?,?)",Object.class,id,status.name());
            return Map.of("id",id);
        });
    }
}
