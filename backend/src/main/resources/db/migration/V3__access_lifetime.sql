-- A capability copied from a JWT must not outlive the access window even at the SQL boundary.
alter table session_family add column access_until timestamptz not null default statement_timestamp()+interval '5 minutes';
update session_family set access_until=statement_timestamp();
create or replace function actor() returns account language sql stable security definer
set search_path=pg_catalog,public as $$
 select a.* from account a join session_family s on a.id=s.account_id
 where capability=sha256(convert_to(current_setting('bw.cap',true),'UTF8'))
 and not revoked and least(access_until,deadline)>statement_timestamp()
$$;
