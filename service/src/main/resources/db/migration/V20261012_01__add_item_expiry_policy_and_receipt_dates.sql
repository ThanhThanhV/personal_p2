-- Expiry settings are separate from shelf_life (inventory holding days).
-- Preserve all historical lot dates; baseline does not infer a receipt policy.
ALTER TABLE scm_inv_service.item
    ADD COLUMN expiry_managed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN expiry_calculation_method VARCHAR(30),
    ADD COLUMN expiry_days INTEGER,
    ADD COLUMN expiry_policy_version BIGINT NOT NULL DEFAULT 1;

ALTER TABLE scm_inv_service.inv_transaction
    ADD COLUMN manufactured_at TIMESTAMPTZ,
    ADD COLUMN expired_at TIMESTAMPTZ;

ALTER TABLE scm_inv_service.lot_master
    ADD COLUMN manufactured_at TIMESTAMPTZ;

-- Follow the current schema policy: application invariants, no FK/CHECK.
CREATE TABLE scm_inv_service.item_expiry_policy_history (
    id BIGINT PRIMARY KEY,
    company_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    policy_version BIGINT NOT NULL,
    expiry_managed BOOLEAN NOT NULL,
    expiry_calculation_method VARCHAR(30),
    expiry_days INTEGER,
    source VARCHAR(30) NOT NULL,
    reason TEXT,
    create_by VARCHAR(255),
    create_date TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by VARCHAR(255),
    modified_date TIMESTAMPTZ,
    status INTEGER NOT NULL DEFAULT 1,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX item_expiry_policy_history_uq_version
    ON scm_inv_service.item_expiry_policy_history (company_id, item_id, policy_version);

-- Item IDs are unique and provide stable baseline IDs inside this new table.
INSERT INTO scm_inv_service.item_expiry_policy_history
    (id, company_id, item_id, policy_version, expiry_managed, source, reason,
     create_by, create_date, update_by, modified_date)
SELECT id, company_id, id, 1, FALSE, 'MIGRATION',
       'Baseline only; historical lot expiry dates are preserved',
       'migration', CURRENT_TIMESTAMP, 'migration', CURRENT_TIMESTAMP
FROM scm_inv_service.item;
