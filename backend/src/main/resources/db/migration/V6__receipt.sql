alter table shipment add received timestamptz;
alter table batch add source_batch_id uuid references batch;
alter table batch drop constraint batch_owner_id_product_id_number_key;
create unique index supplier_code on batch(owner_id,product_id,number) where source_batch_id is null;
create unique index provenance on batch(source_batch_id,owner_id);

create function confirm_receipt(oid uuid,sid uuid) returns void language plpgsql
security definer set search_path=pg_catalog,public,pg_temp as $$
declare lot record;
begin
 perform from purchase_order where id=oid and buyer_org_id=tenant() and (actor()).permission='BUYER' for update;
 if not found then raise sqlstate 'BW409'; end if;
 update shipment set received=clock_timestamp() where id=sid and order_id=oid and received is null;
 if not found then raise sqlstate 'BW409'; end if;
 perform set_config('bw.order',oid::text,true);
 for lot in select b.*,l.units from shipment_line l join batch b on b.id=l.batch_id
    where l.shipment_id=sid order by b.product_id,b.expiry,b.id for update of b loop
    insert into batch(id,owner_id,source_batch_id,product_id,number,expiry,status,on_hand)
    values(gen_random_uuid(),tenant(),lot.id,lot.product_id,lot.number,lot.expiry,lot.status,lot.units)
    on conflict(source_batch_id,owner_id) do update set on_hand=batch.on_hand+excluded.on_hand,
      status=case when excluded.status='ACTIVE' then batch.status else excluded.status end;
 end loop;
end $$;
revoke all on function confirm_receipt from public;
grant execute on function confirm_receipt to bw_app;
