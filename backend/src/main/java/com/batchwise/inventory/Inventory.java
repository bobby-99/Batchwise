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

    @GetMapping("/audit")
    List<Map<String,Object>> audit(@RequestParam(defaultValue="0") @Min(0) int page,
                                   @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return tenants.run(a -> db.queryForList("""
            select entry,occurred_at,action_name,actor_uuid,subject,previous,current_value from history()
            where owner_id=? order by occurred_at desc,entry desc limit ? offset ?
            """,a.org(),size,(long)page*size));
    }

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

    @GetMapping("/expiry-risk")
    List<Map<String,Object>> risk(@RequestParam(defaultValue="30") @Min(0) @Max(365) int days,
                                  @RequestParam(defaultValue="0") @Min(0) int page,
                                  @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return tenants.run(a -> db.queryForList("""
            select id,product_id,number,expiry::text,status,on_hand,reserved,source_batch_id
            from batch where owner_id=? and on_hand>0 and expiry<=(now() at time zone 'Asia/Kolkata')::date+?
            order by batch.expiry,id limit ? offset ?
            """,a.org(),days,size,(long)page*size));
    }

    @GetMapping("/recalls")
    List<Map<String,Object>> trace(@RequestParam(defaultValue="0") @Min(0) int page,
                                   @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return tenants.run(a -> db.queryForList("""
            select * from recall_trace where seller_org_id=? or recipient=?
            order by batch_id,recipient limit ? offset ?
            """,a.org(),a.org(),size,(long)page*size));
    }

    @PostMapping("/recalls/{id}/acknowledge")
    Map<String,UUID> acknowledge(@PathVariable UUID id) {
        return tenants.run(a -> {
            a.require("BUYER");
            if(db.queryForList("select 1 from recall_recipient where recipient=? and batch_id=?",a.org(),id).isEmpty())
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
            db.queryForObject("select acknowledge(?)",Object.class,id);
            return Map.of("id",id);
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
