package com.batchwise.identity;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class RoleGuard implements ApplicationRunner {
    private final JdbcTemplate db;

    RoleGuard(JdbcTemplate db) { this.db=db; }

    @Override
    public void run(ApplicationArguments args) {
        Boolean safe=db.queryForObject("""
            select current_user='bw_app' and not rolsuper and not rolbypassrls
              and row_security_active('batch') and row_security_active('purchase_order')
              and row_security_active('ledger') and row_security_active('allocation')
              and row_security_active('order_line') and row_security_active('request_key')
              and not has_table_privilege('account','SELECT')
              and not has_table_privilege('session_family','UPDATE')
              and not has_schema_privilege('public','CREATE')
            from pg_roles where rolname=current_user
            """,Boolean.class);
        if (!Boolean.TRUE.equals(safe))
            throw new IllegalStateException("Unsafe database privileges or disabled tenant isolation");
    }
}
