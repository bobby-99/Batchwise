package com.batchwise.orders;

import com.batchwise.identity.Tenants;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
class Orders {
    private final Tenants tenants;
    private final JdbcTemplate db;
    private final JsonMapper json;

    Orders(Tenants tenants, JdbcTemplate db, JsonMapper json) {
        this.tenants=tenants;
        this.db=db;
        this.json=json;
    }

    record Line(@NotNull UUID productId,@Positive long units) {}
    record Submit(@NotNull UUID sellerId,@NotEmpty @Size(max=100) List<@NotNull @Valid Line> lines) {}
    record Pick(@NotNull UUID batchId,@Positive long units) {}
    record Manifest(@NotEmpty @Size(max=100) List<@Valid @NotNull Pick> lines) {}
    record Result(UUID id,String state,UUID shipmentId) {
        Result(UUID id,String state) { this(id,state,null); }
    }
    enum Action {
        cancel("CANCELLED"), close("CLOSED"), reject("REJECTED"), ship("SHIPPED");
        final String target;
        Action(String target) { this.target=target; }
    }

    Result submit(String key,Submit input) {
        return tenants.run(a -> {
            a.require("BUYER");
            return once(key,"submit/"+json.writeValueAsString(input),() -> {
                UUID id=UUID.randomUUID();
                db.queryForObject("select reserve(?,?,?::jsonb)",Object.class,id,input.sellerId,
                    json.writeValueAsString(input.lines));
                return new Result(id,"RESERVED");
            });
        });
    }

    Result receive(String key, UUID id, UUID sid) {
        return tenants.run(a -> {
            a.require("BUYER");
            return once(key,"receive/"+id+"/"+sid,() -> {
                if(!a.org().equals(read(id,a.org()).get("buyer_org_id")))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                db.queryForObject("select confirm_receipt(?,?)",Object.class,id,sid);
                return new Result(id,"RECEIVED",sid);
            });
        });
    }

    Result ship(String key,UUID id,Manifest manifest) {
        return tenants.run(a -> {
            a.require("SELLER");
            String lines=manifest==null ? null : json.writeValueAsString(manifest.lines());
            return once(key,"ship/"+id+(lines==null ? "" : lines),() -> {
                if (!a.org().equals(read(id,a.org()).get("seller_org_id")))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                UUID shipment=UUID.randomUUID();
                String state=db.queryForObject("select dispatch(?,?,?::jsonb)",String.class,id,shipment,lines);
                return new Result(id,state,shipment);
            });
        });
    }

    Result transition(String key,UUID id,Action action) {
        if (action==Action.ship) return ship(key,id,null);
        return tenants.run(a -> {
            boolean buyer=action==Action.cancel;
            a.require(buyer ? "BUYER" : "SELLER");
            return once(key,action+"/"+id,() -> {
                var order=read(id,a.org());
                if (!a.org().equals(order.get(buyer ? "buyer_org_id" : "seller_org_id")))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                db.queryForObject("select finish(?,?)",Object.class,id,action.target);
                return new Result(id,action.target);
            });
        });
    }

    private Result once(String key,String fingerprint,Supplier<Result> change) {
        int inserted=db.update("insert into request_key(key,fingerprint) values(?,?) on conflict do nothing",
            key,fingerprint);
        if (inserted==0) {
            var row=db.queryForMap("select fingerprint,result from request_key where key=?",key);
            if (!fingerprint.equals(row.get("fingerprint")))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Idempotency key already used");
            return json.readValue((String)row.get("result"),Result.class);
        }
        Result result=change.get();
        db.update("update request_key set result=? where key=?",json.writeValueAsString(result),key);
        return result;
    }

    private static final String VISIBLE="""
        select id,buyer_org_id,seller_org_id,state,created,deadline,recall_flag(id) as recall_blocked from purchase_order
        where (buyer_org_id=? or seller_org_id=?)
        """;

    private Map<String,Object> read(UUID id,UUID org) {
        var rows=db.queryForList(VISIBLE+" and id=?",org,org,id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }

    Map<String,Object> detail(UUID id) {
        return tenants.run(a -> {
            var order=read(id,a.org());
            order.put("shipments",db.queryForList("""
                select s.id,s.sent,s.received,l.batch_id,l.units from shipment s join shipment_line l on l.shipment_id=s.id
                where s.order_id=? order by s.sent,l.batch_id
                """,id));
            order.put("lines",db.queryForList("select product_id,units from order_line where order_id=? order by product_id",id));
            if (a.org().equals(order.get("seller_org_id")))
                order.put("allocations",db.queryForList("select batch_id,units,shipped from allocation where order_id=? order by batch_id",id));
            return order;
        });
    }

    List<Map<String,Object>> list(int page,int size) {
        return tenants.run(a -> db.queryForList(VISIBLE+" order by created desc,id limit ? offset ?",
            a.org(),a.org(),size,(long)page*size));
    }

    @Scheduled(fixedDelay=10000)
    void expire() {
        // One statement per transaction avoids carrying locks between unrelated orders.
        for (int i=0;i<100;i++)
            if (!Boolean.TRUE.equals(db.queryForObject("select expire_one()",Boolean.class))) break;
    }
}
