create table audit_log(
 id bigint generated always as identity primary key, actor_id uuid, org_id uuid,
 action text not null, occurred timestamptz not null default clock_timestamp(),
 before_row jsonb,after_row jsonb
);
alter table audit_log enable row level security;
create trigger immutable before update or delete or truncate on audit_log
 for each statement execute function immutable_entry();
create function audit_change() returns trigger language plpgsql security definer
set search_path=pg_catalog,public,pg_temp as $$
declare who account;
begin
 who:=actor();
 insert into audit_log(actor_id,org_id,action,before_row,after_row)
 values(who.id,coalesce(who.org_id,(to_jsonb(new)->>'owner_id')::uuid,(to_jsonb(new)->>'buyer_org_id')::uuid),
 tg_table_name||'.'||tg_op,to_jsonb(old),to_jsonb(new));
 return new;
end $$;
revoke all on function audit_change from public;
create trigger audit after insert or update on batch for each row execute function audit_change();
create trigger audit after insert or update on purchase_order for each row execute function audit_change();
create trigger audit after insert or update on allocation for each row execute function audit_change();
create trigger audit after insert or update on order_line for each row execute function audit_change();
create trigger audit after insert or update on shipment for each row execute function audit_change();
create trigger audit after insert or update on shipment_line for each row execute function audit_change();
create trigger audit after insert or update on recall_recipient for each row execute function audit_change();
create index risk on batch(owner_id,expiry,id) where on_hand>0;
create index pending_age on outbox(created) where published is null;
create function lag_seconds() returns bigint language sql stable security definer
set search_path=pg_catalog,public,pg_temp as $$
 select coalesce(extract(epoch from now()-min(created))::bigint,0) from outbox where published is null
$$;
revoke all on function lag_seconds from public;
grant execute on function lag_seconds to bw_publisher;
