create table recall_recipient(
 batch_id uuid references batch, recipient uuid references org,
 acknowledged timestamptz, primary key(batch_id,recipient)
);
alter table recall_recipient enable row level security;
create policy visible on recall_recipient for select using(
 recipient=tenant() or exists(select from batch where id=batch_id and owner_id=tenant()));
grant select on recall_recipient to bw_app;

create function propagate_recall() returns trigger language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 update batch set status='RECALLED' where source_batch_id=new.id;
 insert into recall_recipient(batch_id,recipient)
 select distinct new.id,p.buyer_org_id from shipment_line l
 join shipment s on s.id=l.shipment_id join purchase_order p on p.id=s.order_id
 where l.batch_id=new.id;
 return new;
end $$;
revoke all on function propagate_recall from public;
create trigger trace after update of status on batch for each row
 when (new.status='RECALLED' and new.source_batch_id is null and old.status<>'RECALLED')
 execute function propagate_recall();

insert into recall_recipient(batch_id,recipient)
 select distinct b.id,p.buyer_org_id from batch b join shipment_line l on b.id=l.batch_id
 join shipment s on s.id=l.shipment_id join purchase_order p on p.id=s.order_id
 where b.status='RECALLED';
update batch d set status='RECALLED' from batch b where b.id=d.source_batch_id and b.status='RECALLED';

create function acknowledge(lot uuid) returns void language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 update recall_recipient set acknowledged=coalesce(acknowledged,clock_timestamp())
 where batch_id=lot and recipient=tenant() and (actor()).permission='BUYER';
 if not found then raise sqlstate 'BW409'; end if;
end $$;
revoke all on function acknowledge from public;
grant execute on function acknowledge to bw_app;

create view recall_trace with(security_invoker=true) as
 select r.batch_id,r.recipient,r.acknowledged,p.seller_org_id,
 sum(l.units)::bigint shipped,
 coalesce(sum(l.units) filter(where s.received is null),0)::bigint in_transit,
 coalesce(sum(l.units) filter(where s.received is not null),0)::bigint received
 from recall_recipient r join shipment_line l on l.batch_id=r.batch_id
 join shipment s on s.id=l.shipment_id
 join purchase_order p on p.id=s.order_id and p.buyer_org_id=r.recipient
 group by r.batch_id,r.recipient,r.acknowledged,p.seller_org_id;
grant select on recall_trace to bw_app;

create function recall_flag(oid uuid) returns boolean language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select exists(select from purchase_order p join allocation a on a.order_id=p.id join batch b on b.id=a.batch_id
 where p.id=oid and tenant() in (p.buyer_org_id,p.seller_org_id)
 and p.state in ('RESERVED','PARTIALLY_SHIPPED') and a.units>a.shipped and b.status='RECALLED')
$$;
revoke all on function recall_flag from public;
grant execute on function recall_flag to bw_app;
