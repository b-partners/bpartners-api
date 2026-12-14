alter table "user"
    add column if not exists analysis_consumer_id varchar;

create unique index if not exists user_analysis_consumer_id_uidx on "user" (analysis_consumer_id);
