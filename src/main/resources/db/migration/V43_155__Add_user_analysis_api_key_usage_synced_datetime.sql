ALTER TABLE "user_analysis_api_key"
    ADD COLUMN IF NOT EXISTS usage_synced_datetime timestamp without time zone;
