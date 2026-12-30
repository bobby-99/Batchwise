package com.batchwise.identity;

import java.util.Base64;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.*;
import org.springframework.security.web.csrf.*;

@Configuration
class Security {
    @Bean
    SecretKeySpec signingKey(@Value("${JWT_KEY}") String key) {
        byte[] raw = Base64.getDecoder().decode(key);
        if (raw.length < 32) throw new IllegalArgumentException("JWT_KEY needs at least 256 bits");
        return new SecretKeySpec(raw, "HmacSHA256");
    }

    @Bean
    JwtEncoder encoder(SecretKeySpec key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, SecretKeySpec key,
                              @Value("${COOKIE_SECURE:true}") boolean secure) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieCustomizer(c -> c.secure(secure).sameSite("Strict").path("/auth"));
        AuthenticationEntryPoint unauthorized = (req,res,e) -> problem(res,401);
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(c -> c.csrfTokenRepository(csrf).requireCsrfProtectionMatcher(
                r -> r.getServletPath().startsWith("/auth/") && !"GET".equals(r.getMethod())))
            .logout(l -> l.disable())
            .authorizeHttpRequests(a -> a.requestMatchers("/auth/**","/actuator/health","/error")
                .permitAll().anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized)
                .accessDeniedHandler((req,res,ex) -> problem(res,403)))
            .oauth2ResourceServer(o -> o.authenticationEntryPoint(unauthorized)
                .jwt(j -> j.decoder(NimbusJwtDecoder.withSecretKey(key).build())))
            .build();
    }

    static void problem(HttpServletResponse res,int status) throws java.io.IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.getWriter().printf("{\"status\":%d,\"title\":\"%s\"}",status,
            status==401 ? "Unauthorized" : "Forbidden");
    }
}
