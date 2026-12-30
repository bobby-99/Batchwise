package com.batchwise.identity;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class RoleGuardTest {
    @Test void refusesUnsafeConnection() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForObject(contains("row_security_active"),eq(Boolean.class))).thenReturn(false);
        assertThrows(IllegalStateException.class,()->new RoleGuard(db).run(null));
    }
}
