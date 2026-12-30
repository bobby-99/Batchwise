revoke create on schema public from public;
create table org (
 id uuid primary key, name text not null, kind text not null check(kind in ('PHARMACY','DISTRIBUTOR'))
);
create table account (
 id uuid primary key, org_id uuid not null references org,
 email text unique not null, password_hash text not null,
 permission text not null check(permission in ('BUYER','SELLER','VIEWER'))
);
create table session_family (
 id uuid primary key, account_id uuid not null references account,
 capability bytea unique not null, deadline timestamptz not null, revoked boolean not null default false
);
create table refresh_token (
 digest bytea primary key, family uuid not null references session_family, used boolean not null default false
);
grant select on account,session_family,refresh_token to bw_auth;
grant insert,update on session_family,refresh_token to bw_auth;

create function actor() returns account language sql stable security definer
set search_path=pg_catalog,public as $$
 select a.* from account a join session_family s on a.id=s.account_id
 where capability=sha256(convert_to(current_setting('bw.cap',true),'UTF8'))
 and not revoked and deadline>statement_timestamp()
$$;
revoke execute on function actor() from public;
create function tenant() returns uuid language sql stable security definer
set search_path=pg_catalog,public as $$ select (actor()).org_id $$;
create function identity_info() returns table(user_id uuid,org_id uuid,permission text,kind text)
language sql stable security definer set search_path=pg_catalog,public as $$
 select a.id,a.org_id,a.permission,o.kind from actor() a join org o on o.id=a.org_id
$$;
create view distributors as select id,name from org where kind='DISTRIBUTOR';
create table product(id uuid primary key,name text not null);
create table batch(
 id uuid primary key, owner_id uuid not null references org, product_id uuid not null references product,
 number text not null, expiry date not null,
 status text not null default 'ACTIVE' check(status in ('ACTIVE','QUARANTINED','RECALLED')),
 on_hand bigint not null check(on_hand>=0), reserved bigint not null default 0 check(reserved between 0 and on_hand),
 unique(owner_id,product_id,number)
);
create index fefo on batch(owner_id,product_id,expiry,id);
create table ledger(
 id bigint generated always as identity primary key, batch_id uuid not null references batch,
 order_id uuid, occurred timestamptz not null default clock_timestamp(),
 performed_by uuid references account, hand_delta bigint not null, reserved_delta bigint not null,
 check(hand_delta<>0 or reserved_delta<>0)
);
create index movements on ledger(batch_id,id);
create function record_delta() returns trigger language plpgsql security definer set search_path=pg_catalog,public as $$
begin
 insert into ledger(batch_id,order_id,performed_by,hand_delta,reserved_delta)
 values(new.id,nullif(current_setting('bw.order',true),'')::uuid,(actor()).id,
 new.on_hand-coalesce(old.on_hand,0),new.reserved-coalesce(old.reserved,0));
 return new;
end $$;
create trigger movements after insert or update of on_hand,reserved on batch
 for each row execute function record_delta();
create function immutable_entry() returns trigger language plpgsql as $$
begin raise exception 'append only'; end $$;
create trigger immutable before update or delete or truncate on ledger for each statement execute function immutable_entry();

alter table batch enable row level security;
create policy own on batch using(owner_id=tenant()) with check(owner_id=tenant());
alter table ledger enable row level security;
create policy own on ledger for select using(exists(select from batch where id=batch_id));
grant select on distributors,product,batch,ledger to bw_app;

create function receive(lot uuid,sku uuid,code text,expires date,units bigint) returns void
language plpgsql security definer set search_path=pg_catalog,public as $$
begin
 if not exists(select from identity_info() where permission='SELLER' and kind='DISTRIBUTOR')
 or units<=0 or expires<(now() at time zone 'Asia/Kolkata')::date then raise sqlstate 'BW409'; end if;
 insert into batch(id,owner_id,product_id,number,expiry,on_hand) values(lot,tenant(),sku,code,expires,units);
end $$;
create function mark(lot uuid,target text) returns void language plpgsql security definer set search_path=pg_catalog,public as $$
begin
 update batch set status=target where id=lot and owner_id=tenant() and status<>'RECALLED' and status<>target
 and exists(select from identity_info() where permission='SELLER' and kind='DISTRIBUTOR');
 if not found then raise sqlstate 'BW409'; end if;
end $$;
