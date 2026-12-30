create table outbox(
 id uuid primary key default gen_random_uuid(), org_id uuid not null references org,
 kind text not null, subject uuid not null, version int not null default 1,
 created timestamptz not null default clock_timestamp(), published timestamptz,
 retry_at timestamptz not null default clock_timestamp(), attempts int not null default 0
);
create index due_events on outbox(retry_at,created) where published is null;
create table notification(
 event_id uuid primary key references outbox, org_id uuid not null references org,
 kind text not null,subject uuid not null,created timestamptz not null
);
create index inbox on notification(org_id,created desc,event_id);
alter table outbox enable row level security;
alter table notification enable row level security;
create policy inbox on notification for select using(org_id=tenant());
grant select on notification to bw_app;

create function emit_event() returns trigger language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
declare po purchase_order;
begin
 if tg_table_name='purchase_order' then
    insert into outbox(org_id,kind,subject)
    select org_id,'order.'||new.state,new.id from (values(new.buyer_org_id),(new.seller_org_id)) recipients(org_id);
 elsif tg_table_name='shipment' then
    select * into po from purchase_order where id=new.order_id;
    insert into outbox(org_id,kind,subject)
      values(case when tg_op='INSERT' then po.buyer_org_id else po.seller_org_id end,
      case when tg_op='INSERT' then 'shipment.sent' else 'shipment.received' end,new.id);
 elsif tg_table_name='recall_recipient' then
    insert into outbox(org_id,kind,subject)
    select case when tg_op='INSERT' then new.recipient else owner_id end,
       case when tg_op='INSERT' then 'recall.notice' else 'recall.acknowledged' end,new.batch_id
    from batch where id=new.batch_id;
 else
    insert into outbox(org_id,kind,subject) values(new.owner_id,'batch.'||new.status,new.id);
 end if;
 return new;
end $$;
revoke all on function emit_event from public;
create trigger order_event after insert or update of state on purchase_order for each row execute function emit_event();
create trigger shipment_event after insert or update of received on shipment for each row execute function emit_event();
create trigger recall_event after insert or update on recall_recipient for each row execute function emit_event();
create trigger batch_event after insert or update of status on batch for each row execute function emit_event();

create function claim_events() returns table(event_id uuid,event_version int)
language sql security definer set search_path=pg_catalog,public,pg_temp as $$
 with due as (select id from outbox where published is null and retry_at<=now()
              order by created,id limit 6 for update skip locked)
 update outbox o set attempts=attempts+1,retry_at=now()+interval '1 minute'*least(30,attempts+1)
 from due where o.id=due.id returning o.id,o.version
$$;
create function confirmed(eid uuid) returns void language sql security definer
set search_path=pg_catalog,public,pg_temp as $$
 update outbox set published=now() where id=eid and published is null
$$;
create function deliver(eid uuid,v int) returns void language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
begin
 if v is distinct from 1 or not exists(select from outbox where id=eid and version=v)
 then raise sqlstate 'BW409'; end if;
 insert into notification select id,org_id,kind,subject,created from outbox where id=eid
 on conflict(event_id) do nothing;
end $$;
revoke all on function claim_events,confirmed,deliver from public;
grant execute on function claim_events,confirmed to bw_publisher;
grant execute on function deliver to bw_consumer;
