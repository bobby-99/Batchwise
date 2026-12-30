package com.batchwise.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/orders")
class OrderApi {
    private final Orders orders;
    OrderApi(Orders orders) { this.orders=orders; }

    @PostMapping
    Orders.Result submit(@RequestHeader("Idempotency-Key") @Pattern(regexp="[!-~]{1,128}") String key,
                         @Valid @RequestBody Orders.Submit input) {
        return orders.submit(key,input);
    }

    @PostMapping("/{id}/{action}")
    Orders.Result transition(@RequestHeader("Idempotency-Key") @Pattern(regexp="[!-~]{1,128}") String key,
                             @PathVariable UUID id,@PathVariable Orders.Action action,
                             @RequestBody(required=false) byte[] body) {
        if (body!=null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return orders.transition(key,id,action);
    }

    @PostMapping("/{id}/shipments")
    Orders.Result ship(@RequestHeader("Idempotency-Key") @Pattern(regexp="[!-~]{1,128}") String key,
                       @PathVariable UUID id,@Valid @RequestBody Orders.Manifest input) {
        return orders.ship(key,id,input);
    }

    @PostMapping("/{id}/shipments/{sid}/receive")
    Orders.Result receive(@RequestHeader("Idempotency-Key") @Pattern(regexp="[!-~]{1,128}") String key,
                          @PathVariable UUID id,@PathVariable UUID sid,
                          @RequestBody(required=false) byte[] body) {
        if(body!=null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return orders.receive(key,id,sid);
    }

    @GetMapping("/{id}")
    Map<String,Object> detail(@PathVariable UUID id) { return orders.detail(id); }

    @GetMapping
    List<Map<String,Object>> list(@RequestParam(defaultValue="0") @Min(0) int page,
                                  @RequestParam(defaultValue="25") @Min(1) @Max(100) int size) {
        return orders.list(page,size);
    }
}
