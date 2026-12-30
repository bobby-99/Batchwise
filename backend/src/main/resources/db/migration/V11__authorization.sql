-- Definer-only helpers and trigger functions are never callable by login roles.
revoke all on function record_delta,immutable_entry from public;
alter function reserve rename to reserve_internal;
revoke all on function reserve_internal from bw_app;
create function reserve(oid uuid,seller uuid,lines jsonb) returns void
language plpgsql security definer set search_path=pg_catalog,public,pg_temp as $$
begin
 if lines is null or jsonb_typeof(lines)<>'array' then raise sqlstate 'BW409'; end if;
 -- Do not let an unrelated caller attach a stock movement to another order.
 perform set_config('bw.order','',true);
 perform reserve_internal(oid,seller,lines);
end $$;
revoke all on function reserve from public;
grant execute on function reserve to bw_app;

create or replace function receive(lot uuid,sku uuid,code text,expires date,units bigint) returns void
language plpgsql security definer set search_path=pg_catalog,public,pg_temp as $$
begin
 if not exists(select from identity_info() where permission='SELLER' and kind='DISTRIBUTOR')
 or units<=0 or expires<(clock_timestamp() at time zone 'Asia/Kolkata')::date then raise sqlstate 'BW409'; end if;
 perform set_config('bw.order','',true);
 insert into batch(id,owner_id,product_id,number,expiry,on_hand) values(lot,tenant(),sku,code,expires,units);
end $$;

-- Acknowledgement retries must not generate additional events or audit records.
create or replace function acknowledge(lot uuid) returns void language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 perform from recall_recipient where batch_id=lot and recipient=tenant()
   and (actor()).permission='BUYER' for update;
 if not found then raise sqlstate 'BW409'; end if;
 update recall_recipient set acknowledged=clock_timestamp()
 where batch_id=lot and recipient=tenant() and acknowledged is null;
end $$;

-- Completed responses are immutable to the request role.
create policy pending on request_key as restrictive for update
 using(result is null) with check(result is not null);
