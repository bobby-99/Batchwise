-- Resolve every application relation before any caller-created temporary relation.
alter function actor() set search_path=pg_catalog,public,pg_temp;
alter function tenant() set search_path=pg_catalog,public,pg_temp;
alter function identity_info() set search_path=pg_catalog,public,pg_temp;
alter function record_delta() set search_path=pg_catalog,public,pg_temp;
alter function receive set search_path=pg_catalog,public,pg_temp;
alter function mark set search_path=pg_catalog,public,pg_temp;
alter function reserve set search_path=pg_catalog,public,pg_temp;
alter function finish set search_path=pg_catalog,public,pg_temp;
alter function expire_one() set search_path=pg_catalog,public,pg_temp;
