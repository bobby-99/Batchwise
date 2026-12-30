\getenv pw DEMO_PASSWORD
begin;
create extension if not exists pgcrypto;
insert into org values
 ('00000000-0000-4000-8000-000000000001','Sample Wholesale','DISTRIBUTOR'),
 ('00000000-0000-4000-8000-000000000002','Sample Pharmacy','PHARMACY')
 on conflict do nothing;
insert into account values
 (gen_random_uuid(),'00000000-0000-4000-8000-000000000001','seller@fake.test',crypt(:'pw',gen_salt('bf',12)),'SELLER'),
 (gen_random_uuid(),'00000000-0000-4000-8000-000000000002','buyer@fake.test',crypt(:'pw',gen_salt('bf',12)),'BUYER')
 on conflict do nothing;
insert into product values ('00000000-0000-4000-8000-000000000003','Example tablets, pack of 10') on conflict do nothing;
insert into batch(id,owner_id,product_id,number,expiry,on_hand) values
 (gen_random_uuid(),'00000000-0000-4000-8000-000000000001','00000000-0000-4000-8000-000000000003',
 'DEMO-001',(now() at time zone 'Asia/Kolkata')::date+90,50) on conflict do nothing;
commit;
