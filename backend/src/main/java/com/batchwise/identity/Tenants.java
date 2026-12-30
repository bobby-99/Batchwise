package com.batchwise.identity;

import java.util.UUID;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Tenants {
    private final JdbcTemplate db;

    public Tenants(JdbcTemplate db) { this.db=db; }

    public record Actor(UUID user, UUID org, String permission, String kind) {
        public void require(String role) {
            String type = role.equals("BUYER") ? "PHARMACY" : "DISTRIBUTOR";
            if (!role.equals(permission) || !type.equals(kind))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @Transactional
    public <T> T run(Function<Actor,T> operation) {
        Jwt jwt=(Jwt) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        db.queryForObject("select set_config('bw.cap',?,true)",String.class,jwt.getClaimAsString("cap"));
        var actors=db.query("select * from identity_info()", (r,i) ->
            new Actor(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4)));
        if (actors.isEmpty() || !actors.getFirst().user.toString().equals(jwt.getSubject()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return operation.apply(actors.getFirst());
    }
}
