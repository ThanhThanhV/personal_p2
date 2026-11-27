ALTER TABLE scm_inv_service.log_sync_data
    ADD COLUMN IF NOT EXISTS replay_key varchar(100),
    ADD COLUMN IF NOT EXISTS replay_payload jsonb;

CREATE UNIQUE INDEX IF NOT EXISTS log_sync_data_replay_key_unique
    ON scm_inv_service.log_sync_data(company_id,replay_key) WHERE replay_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS log_sync_data_backdate_pending
    ON scm_inv_service.log_sync_data(company_id,id)
    WHERE type='INV-BACKDATE' AND state='INIT';
