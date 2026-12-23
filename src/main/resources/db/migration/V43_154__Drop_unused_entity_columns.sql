alter table "user"
    drop column if exists bridge_item_id,
    drop column if exists bridge_item_updated_at,
    drop column if exists bridge_item_last_refresh,
    drop column if exists bank_connection_status;

drop type if exists bank_connection_status;

alter table "account_holder"
    drop column if exists verification_status;

drop type if exists verification_status;
