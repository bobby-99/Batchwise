-- A challenge uses distinct organisations and short-lived credentials with no refresh.
create table challenge_run (
 id uuid primary key default gen_random_uuid(),
 supplier uuid unique not null references org,
 first_buyer uuid unique not null references org,
 second_buyer uuid unique not null references org,
 writes int not null default 0
);
alter table challenge_run enable row level security;

create function open_challenge() returns table(supplier_id uuid, seller_user uuid, buyer_user uuid, other_user uuid)
language plpgsql security definer set search_path=pg_catalog,public,pg_temp as $$
declare a uuid:=gen_random_uuid(); b uuid:=gen_random_uuid();
begin
 perform pg_advisory_xact_lock(180822);
 if (select count(*) from challenge_run)>=200 then raise sqlstate 'BW429'; end if;
 supplier_id:=gen_random_uuid();
 seller_user:=gen_random_uuid();
 buyer_user:=gen_random_uuid();
 other_user:=gen_random_uuid();
 insert into org values(supplier_id,'Meridian Supply','DISTRIBUTOR'),
    (a,'Cedar Pharmacy','PHARMACY'),(b,'Lakeview Chemists','PHARMACY');
 insert into challenge_run(supplier,first_buyer,second_buyer) values(supplier_id,a,b);
 insert into account values(seller_user,supplier_id,seller_user||'@demo.invalid','!','SELLER'),
    (buyer_user,a,buyer_user||'@demo.invalid','!','BUYER'),(other_user,b,other_user||'@demo.invalid','!','BUYER');
 insert into batch(id,owner_id,product_id,number,expiry,on_hand)
 values(gen_random_uuid(),supplier_id,'facade00-0000-4000-8000-000000000001','LAB-50',
   (now() at time zone 'Asia/Kolkata')::date+90,50);
 return next;
end $$;
revoke all on function open_challenge from public;
grant execute on function open_challenge to bw_auth;

create or replace function compatible(buyer_id uuid,seller_id uuid) returns boolean language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select exists(select from challenge_run where supplier=seller_id and buyer_id in (first_buyer,second_buyer))
 or exists(select from demo_scenario where active and buyer=buyer_id and seller=seller_id)
 or (not exists(select from demo_scenario where buyer=buyer_id or seller=seller_id)
 and not exists(select from challenge_run where supplier=seller_id or buyer_id in (first_buyer,second_buyer,supplier)))
$$;

-- Fixed budgets bound retained demo history without deleting immutable business records.
alter table demo_scenario add writes int not null default 0;
create function limit_examples() returns trigger language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
declare total int; who uuid;
begin
 if tg_table_name='demo_scenario' then
    if (select count(*) from demo_scenario)>=100 then raise sqlstate 'BW429'; end if;
    return new;
 end if;
 if tg_table_name='session_family' then
    select org_id into who from account where id=new.account_id;
 elsif tg_table_name='refresh_token' then
    select a.org_id into who from account a join session_family f on f.account_id=a.id where f.id=new.family;
 else
    who:=tenant();
 end if;
 if who is null then return new; end if;
 update challenge_run set writes=writes+1 where who in (supplier,first_buyer,second_buyer) returning writes into total;
 if found then
   if total>150 then raise sqlstate 'BW429'; end if;
 else
   update demo_scenario set writes=writes+1 where active and who in (buyer,seller) returning writes into total;
   if total>600 then raise sqlstate 'BW429'; end if;
 end if;
 return new;
end $$;
revoke all on function limit_examples from public;
create trigger limit_scenarios before insert on demo_scenario for each row execute function limit_examples();
create trigger limit_writes before insert on audit_log for each row execute function limit_examples();
create trigger limit_sessions before insert on session_family for each row execute function limit_examples();
create trigger limit_tokens before insert on refresh_token for each row execute function limit_examples();

create index audit_history on audit_log(org_id,occurred desc,id desc);
create function history() returns table(owner_id uuid,entry bigint,occurred_at timestamptz,action_name text,
 actor_uuid uuid, subject text, previous text,current_value text)
language sql stable security definer set search_path=pg_catalog,public,pg_temp as $$
 select org_id,id,occurred,action,actor_id,
 coalesce(after_row->>'id',after_row->>'order_id',after_row->>'shipment_id',after_row->>'batch_id'),
 coalesce(before_row->>'state',before_row->>'status',before_row->>'received'),
 coalesce(after_row->>'state',after_row->>'status',after_row->>'received',after_row->>'acknowledged')
 from audit_log where org_id=tenant()
$$;
revoke all on function history from public;
grant execute on function history to bw_app;
