\getenv publisher PUBLISHER_PASSWORD
\getenv consumer CONSUMER_PASSWORD
begin;
create role bw_publisher login nosuperuser nobypassrls password :'publisher';
create role bw_consumer login nosuperuser nobypassrls password :'consumer';
commit;
