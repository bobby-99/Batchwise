alter table purchase_order drop constraint purchase_order_state_check,
 add check(state in ('RESERVED','PARTIALLY_SHIPPED','SHIPPED','CLOSED','CANCELLED','EXPIRED','REJECTED'));
alter table allocation add shipped bigint not null default 0 check(shipped between 0 and units);
create table shipment(
 id uuid primary key, order_id uuid not null references purchase_order,
 sent timestamptz not null default clock_timestamp()
);
create index dispatches on shipment(order_id,sent);
create table shipment_line(
 shipment_id uuid references shipment, batch_id uuid references batch,
 units bigint not null check(units>0), primary key(shipment_id,batch_id)
);
create index trace_lot on shipment_line(batch_id,shipment_id);
insert into shipment select id,id,created from purchase_order where state='SHIPPED';
insert into shipment_line select s.id,a.batch_id,a.units from shipment s join allocation a using(order_id);
update allocation set shipped=units where order_id in (select order_id from shipment);
alter table shipment enable row level security;
alter table shipment_line enable row level security;
create policy parties on shipment for select using(exists(select from purchase_order where id=order_id));
create policy parties on shipment_line for select using(exists(select from shipment where id=shipment_id));
grant select on shipment,shipment_line to bw_app;

create function dispatch(oid uuid,sid uuid,items jsonb) returns text
language plpgsql security definer set search_path=pg_catalog,public,pg_temp as $$
declare po purchase_order; lot record; qty bigint; matched int:=0; outcome text;
begin
 select * into po from purchase_order where id=oid and seller_org_id=tenant()
   and (actor()).permission='SELLER' and state in ('RESERVED','PARTIALLY_SHIPPED') for update;
 if not found or jsonb_array_length(items) not between 1 and 100 then raise sqlstate 'BW409'; end if;
 perform set_config('bw.order',oid::text,true);
 insert into shipment(id,order_id) values(sid,oid);
 for lot in select b.*,a.units-a.shipped remaining from allocation a join batch b on b.id=a.batch_id
   where order_id=oid and a.shipped<a.units order by product_id,expiry,id for update of b loop
   qty:=lot.remaining;
   if items is not null then
     select x.units into qty from jsonb_to_recordset(items) x("batchId" uuid,units bigint) where x."batchId"=lot.id;
     if not found then continue; end if;
   end if;
   if qty is null or qty<=0 or qty>lot.remaining or lot.status<>'ACTIVE'
      or lot.expiry<(clock_timestamp() at time zone 'Asia/Kolkata')::date then raise sqlstate 'BW409'; end if;
   matched:=matched+1;
   insert into shipment_line values(sid,lot.id,qty);
   update allocation set shipped=shipped+qty where order_id=oid and batch_id=lot.id;
   update batch set reserved=reserved-qty,on_hand=on_hand-qty where id=lot.id;
 end loop;
 if matched=0 or matched<>jsonb_array_length(items) or
    (po.state='RESERVED' and po.deadline<=clock_timestamp()) then raise sqlstate 'BW409'; end if;
 outcome:=case when exists(select from allocation where order_id=oid and shipped<units)
   then 'PARTIALLY_SHIPPED' else 'SHIPPED' end;
 update purchase_order set state=outcome where id=oid;
 return outcome;
end $$;
revoke all on function dispatch from public;
grant execute on function dispatch to bw_app;

create or replace function finish(oid uuid,target text) returns void
language plpgsql security definer set search_path=pg_catalog,public,pg_temp as $$
declare po purchase_order; lot record;
begin
 select * into po from purchase_order where id=oid and state in ('RESERVED','PARTIALLY_SHIPPED') and (
   target='EXPIRED' and state='RESERVED' and deadline<=clock_timestamp() or
   target='CANCELLED' and buyer_org_id=tenant() and (actor()).permission='BUYER' or
   target=case when state='RESERVED' then 'REJECTED' else 'CLOSED' end
     and seller_org_id=tenant() and (actor()).permission='SELLER') for update;
 if not found then raise sqlstate 'BW409'; end if;
 perform set_config('bw.order',oid::text,true);
 for lot in select b.id,a.units-a.shipped remaining from allocation a join batch b on b.id=a.batch_id
   where order_id=oid and a.shipped<a.units order by product_id,expiry,id for update of b loop
   update batch set reserved=reserved-lot.remaining where id=lot.id;
 end loop;
 if po.state='RESERVED' and target<>'EXPIRED' and po.deadline<=clock_timestamp() then raise sqlstate 'BW409'; end if;
 update purchase_order set state=target where id=oid;
end $$;
