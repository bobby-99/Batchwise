package com.batchwise.identity;

import com.zaxxer.hikari.*;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/auth")
class Auth {
    private final HikariDataSource pool;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final JwtEncoder encoder;
    private final boolean secure;
    private final VisitorLimits limits;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
    private final SecureRandom random = new SecureRandom();
    private final String dummy = bcrypt.encode(UUID.randomUUID().toString());

    Auth(@Value("${DB_URL}") String url, @Value("${AUTH_PASSWORD}") String password,
         @Value("${COOKIE_SECURE:true}") boolean secure, JwtEncoder encoder, VisitorLimits limits) {
        this.limits=limits;
        var config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername("bw_auth");
        config.setPassword(password);
        config.setMaximumPoolSize(4);
        pool = new HikariDataSource(config);
        db = new JdbcTemplate(pool);
        tx = new TransactionTemplate(new JdbcTransactionManager(pool));
        this.encoder = encoder;
        this.secure = secure;
    }

    @PreDestroy void close() { pool.close(); }

    record Login(@NotBlank @Email String email, @NotBlank @Size(max=72) String password) {}
    record Access(String accessToken) {}

    @GetMapping("/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token",token.getToken());
    }

    @Value("${DEMO_ENABLED:false}")
    private boolean demoEnabled;
    void allowDemo() {
        if(!demoEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        limits.check("demo",20);
    }

    @GetMapping("/features")
    Map<String,Boolean> features() {
        return Map.of("demo",demoEnabled);
    }

    record Run(UUID sellerId,String seller,String buyer,String other) {}

    @PostMapping("/challenge")
    Run challenge() {
        if(!demoEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        limits.check("challenge",8);
        return tx.execute(status -> {
            var row=db.queryForMap("select * from open_challenge()");
            return new Run((UUID)row.get("supplier_id"),temporary((UUID)row.get("seller_user")),
                temporary((UUID)row.get("buyer_user")),temporary((UUID)row.get("other_user")));
        });
    }

    private String temporary(UUID user) {
        String cap=secret();
        db.update("insert into session_family(id,account_id,capability,deadline) values(?,?,?,now()+interval '5 minutes')",
            UUID.randomUUID(),user,digest(cap));
        return access(user,cap).accessToken();
    }

    enum Role { BUYER, SELLER }

    @PostMapping("/demo/{role}")
    ResponseEntity<Access> demo(@PathVariable Role role) {
        allowDemo();
        return tx.execute(s -> issue(UUID.randomUUID(),
            db.queryForObject("select demo_account(?)",UUID.class,role.name()),true));
    }

    @PostMapping("/login")
    ResponseEntity<Access> login(@Valid @RequestBody Login login) {
        limits.check("login",30);
        var users = db.queryForList("select id,password_hash from account where email=?", login.email());
        String hash = users.isEmpty() ? dummy : (String) users.getFirst().get("password_hash");
        if (login.password().getBytes(StandardCharsets.UTF_8).length > 72 ||
            !bcrypt.matches(login.password(),hash) || users.isEmpty()) throw unauthorized();
        return tx.execute(s -> issue(UUID.randomUUID(),(UUID) users.getFirst().get("id"),true));
    }

    @PostMapping("/refresh")
    ResponseEntity<Access> refresh(@CookieValue(defaultValue="") String refresh) {
        var result = tx.execute(s -> {
            var rows = db.queryForList("""
                select f.id,account_id,used from refresh_token t join session_family f on family=f.id
                where digest=? and not revoked and deadline>clock_timestamp() for update of f,t
                """, digest(refresh));
            if (rows.isEmpty()) return null;
            var row = rows.getFirst();
            UUID family = (UUID) row.get("id");
            if (Boolean.TRUE.equals(row.get("used"))) {
                db.update("update session_family set revoked=true where id=?",family);
                return null;
            }
            db.update("update refresh_token set used=true where digest=?",digest(refresh));
            return issue(family,(UUID)row.get("account_id"),false);
        });
        // Throw outside the transaction so replay revocation commits.
        if (result == null) throw unauthorized();
        return result;
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(defaultValue="") String refresh) {
        db.update("update session_family set revoked=true where id=(select family from refresh_token where digest=?)",
            digest(refresh));
        return ResponseEntity.noContent().header("Set-Cookie",cookie("",0)).build();
    }

    private ResponseEntity<Access> issue(UUID family,UUID user,boolean fresh) {
        String cap = secret();
        String refresh = secret();
        if (fresh) {
            db.update("insert into session_family(id,account_id,capability,deadline) values(?,?,?,now()+interval '7 days')",
                family,user,digest(cap));
        } else {
            db.update("update session_family set capability=?,access_until=now()+interval '5 minutes' where id=?",digest(cap),family);
        }
        db.update("insert into refresh_token(digest,family) values(?,?)",digest(refresh),family);
        return ResponseEntity.ok().header("Set-Cookie",cookie(refresh,604800)).body(access(user,cap));
    }

    private Access access(UUID user,String cap) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().subject(user.toString()).issuedAt(now)
            .expiresAt(now.plusSeconds(300)).claim("cap",cap).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String jwt = encoder.encode(JwtEncoderParameters.from(header,claims)).getTokenValue();
        return new Access(jwt);
    }

    private String cookie(String value,int age) {
        return ResponseCookie.from("refresh",value).path("/auth").secure(secure).httpOnly(true)
            .sameSite("Strict").maxAge(age).build().toString();
    }

    private String secret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}

