\getenv app APP_PASSWORD
\getenv auth AUTH_PASSWORD
create role bw_app login nosuperuser nobypassrls password :'app';
create role bw_auth login nosuperuser nobypassrls password :'auth';
