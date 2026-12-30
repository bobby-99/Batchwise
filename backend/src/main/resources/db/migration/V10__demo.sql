insert into product values('facade00-0000-4000-8000-000000000001','Demo tablets') on conflict do nothing;
create table demo_scenario(
 id uuid primary key, buyer uuid unique not null references org,seller uuid unique not null references org,
 active boolean not null default true
);
create unique index current_demo on demo_scenario(active) where active;
alter table demo_scenario enable row level security;

create function compatible(buyer_id uuid,seller_id uuid) returns boolean language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select exists(select from demo_scenario where active and buyer=buyer_id and seller=seller_id)
 or not exists(select from demo_scenario where buyer=buyer_id or seller=seller_id)
$$;
revoke all on function compatible from public;
create function check_scenario() returns trigger language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 if not compatible(new.buyer_org_id,new.seller_org_id) then raise sqlstate 'BW409'; end if;
 return new;
end $$;
revoke all on function check_scenario from public;
create trigger isolate_demo before insert on purchase_order for each row execute function check_scenario();

create function directory() returns table(id uuid,name text) language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select o.id,o.name from org o where o.kind='DISTRIBUTOR' and tenant() is not null
 and (compatible(tenant(),o.id) or o.id=tenant())
 and not exists(select from demo_scenario where seller=tenant() and seller<>o.id)
$$;
revoke all on function directory from public;
grant execute on function directory to bw_app;
create or replace view distributors as select * from directory();

create function start_scenario() returns void language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
declare pharmacy uuid:=gen_random_uuid(); supplier uuid:=gen_random_uuid(); sku uuid;
begin
 insert into org values(pharmacy,'Demo Pharmacy','PHARMACY'),(supplier,'Demo Supply','DISTRIBUTOR');
 insert into demo_scenario(id,buyer,seller) values(gen_random_uuid(),pharmacy,supplier);
 insert into account values(gen_random_uuid(),pharmacy,pharmacy||'@demo.invalid','!','BUYER'),
   (gen_random_uuid(),supplier,supplier||'@demo.invalid','!','SELLER');
 sku:='facade00-0000-4000-8000-000000000001';
 insert into batch(id,owner_id,product_id,number,expiry,on_hand)
 values(gen_random_uuid(),supplier,sku,'DEMO-001',(now() at time zone 'Asia/Kolkata')::date+20,50);
end $$;
revoke all on function start_scenario from public;

create function demo_account(wanted text) returns uuid language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 perform pg_advisory_xact_lock(180821);
 if not exists(select from demo_scenario where active) then perform start_scenario(); end if;
 return (select a.id from demo_scenario d join account a on a.org_id in (d.buyer,d.seller)
         where d.active and a.permission=wanted and wanted in ('SELLER','BUYER'));
end $$;
revoke all on function demo_account from public;
grant execute on function demo_account to bw_auth;

create function reset_demo() returns void language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
declare scenario demo_scenario;
begin
 perform pg_advisory_xact_lock(180821);
 select * into scenario from demo_scenario where active and tenant() in (buyer,seller)
   and (actor()).permission in ('SELLER','BUYER') for update;
 if not found then raise sqlstate 'BW403'; end if;
 update demo_scenario set active=false where id=scenario.id;
 update session_family set revoked=true where account_id in
   (select id from account where org_id in (scenario.buyer,scenario.seller));
 perform start_scenario();
end $$;
revoke all on function reset_demo from public;
grant execute on function reset_demo to bw_app;
create function is_demo() returns boolean language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select exists(select from demo_scenario where active and tenant() in (buyer,seller))
$$;
revoke all on function is_demo from public;
grant execute on function is_demo to bw_app;
