create table purchase_order(
 id uuid primary key,buyer_org_id uuid not null references org,seller_org_id uuid not null references org,
 state text not null check(state in ('RESERVED','SHIPPED','CANCELLED','REJECTED','EXPIRED')),
 created timestamptz not null default clock_timestamp(), deadline timestamptz not null,
 check(buyer_org_id<>seller_org_id)
);
create index purchases on purchase_order(buyer_org_id,created desc,id);
create index sales on purchase_order(seller_org_id,created desc,id);
create index expiry_queue on purchase_order(deadline) where state='RESERVED';
alter table ledger add foreign key(order_id) references purchase_order;
create table order_line(
 order_id uuid references purchase_order,product_id uuid references product,
 units bigint not null check(units>0),primary key(order_id,product_id)
);
create table allocation(
 order_id uuid references purchase_order,batch_id uuid references batch,
 units bigint not null check(units>0),primary key(order_id,batch_id)
);
create table request_key(
 org_id uuid default tenant() references org, key text, fingerprint text not null,
 result text, primary key(org_id,key)
);
alter table purchase_order enable row level security;
create policy participants on purchase_order for select using(tenant() in (buyer_org_id,seller_org_id));
alter table order_line enable row level security;
create policy participants on order_line for select using(exists(select from purchase_order where id=order_id));
alter table allocation enable row level security;
create policy seller on allocation for select using(exists(select from batch where id=batch_id));
alter table request_key enable row level security;
create policy requester on request_key using(org_id=tenant()) with check(org_id=tenant());
grant select on purchase_order,order_line,allocation,request_key to bw_app;
grant insert(key,fingerprint),update(result) on request_key to bw_app;

create function reserve(oid uuid,seller uuid,lines jsonb) returns void
language plpgsql security definer set search_path=pg_catalog,public as $$
declare
 item record;
 lot record;
 needed bigint;
 taken bigint;
begin
 if not exists(select from identity_info() where kind='PHARMACY' and permission='BUYER')
 or not exists(select from distributors where id=seller)
 or jsonb_array_length(lines) not between 1 and 100 then raise sqlstate 'BW409'; end if;
 insert into purchase_order(id,buyer_org_id,seller_org_id,state,deadline)
 values(oid,tenant(),seller,'RESERVED',clock_timestamp()+interval '30 minutes');
 perform set_config('bw.order',oid::text,true);
 for item in select * from jsonb_to_recordset(lines) as l("productId" uuid,units bigint) order by 1 loop
   needed:=item.units;
   insert into order_line values(oid,item."productId",needed);
   for lot in select * from batch where owner_id=seller and product_id=item."productId"
     and status='ACTIVE' and expiry>=(clock_timestamp() at time zone 'Asia/Kolkata')::date
     and on_hand>reserved order by product_id,expiry,id for update loop
     taken:=least(needed,lot.on_hand-lot.reserved);
     update batch set reserved=reserved+taken where id=lot.id;
     insert into allocation values(oid,lot.id,taken);
     needed:=needed-taken;
     exit when needed=0;
   end loop;
   if needed<>0 then raise sqlstate 'BW409'; end if;
 end loop;
end $$;

create function finish(oid uuid,target text) returns void
language plpgsql security definer set search_path=pg_catalog,public as $$
declare
 po purchase_order;
 lot record;
 ship boolean:=target='SHIPPED';
begin
 select * into po from purchase_order where id=oid and
 (target='EXPIRED' and deadline<=clock_timestamp() or
 target='CANCELLED' and buyer_org_id=tenant() and (actor()).permission='BUYER' or
 target in ('REJECTED','SHIPPED') and seller_org_id=tenant() and (actor()).permission='SELLER')
 for update;
 if not found or po.state<>'RESERVED' then raise sqlstate 'BW409'; end if;
 perform set_config('bw.order',oid::text,true);
 for lot in select b.*,a.units from allocation a join batch b on b.id=a.batch_id
   where order_id=oid order by b.product_id,b.expiry,b.id for update of b loop
   if ship and (lot.status<>'ACTIVE' or lot.expiry<(clock_timestamp() at time zone 'Asia/Kolkata')::date)
   then raise sqlstate 'BW409'; end if;
   update batch set reserved=reserved-lot.units,on_hand=on_hand-case when ship then lot.units else 0 end
   where id=lot.id;
 end loop;
 if target<>'EXPIRED' and po.deadline<=clock_timestamp() then raise sqlstate 'BW409'; end if;
 update purchase_order set state=target where id=oid;
end $$;

create function expire_one() returns boolean language plpgsql security definer set search_path=pg_catalog,public as $$
declare oid uuid;
begin
 select id into oid from purchase_order where state='RESERVED' and deadline<=now()
 order by deadline limit 1 for update skip locked;
 if not found then return false; end if;
 perform finish(oid,'EXPIRED');
 return true;
end $$;

revoke execute on function receive,mark,reserve,finish,expire_one,identity_info,tenant from public;
grant execute on function receive,mark,reserve,finish,expire_one,identity_info,tenant to bw_app;
