\getenv publisher PUBLISHER_PASSWORD
\getenv consumer CONSUMER_PASSWORD
create role bw_publisher login nosuperuser nobypassrls password :'publisher';
create role bw_consumer login nosuperuser nobypassrls password :'consumer';
\getenv app APP_PASSWORD
\getenv auth AUTH_PASSWORD
create role bw_app login nosuperuser nobypassrls password :'app';
create role bw_auth login nosuperuser nobypassrls password :'auth';
