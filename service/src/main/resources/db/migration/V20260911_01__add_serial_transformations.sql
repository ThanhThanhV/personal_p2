-- Giu nguyen ba bang serial. serial_transaction duoc mo rong de luu quan he
-- doi 1-1, tach 1-N va gop N-1 ma khong tao them bang lich su rieng.

ALTER TABLE scm_inv_service.serial_transaction
    ADD COLUMN transformation_id BIGINT,
    ADD COLUMN transformation_type VARCHAR(32),
    ADD COLUMN relation_type VARCHAR(16),
    ADD COLUMN related_serial_id BIGINT,
    ADD COLUMN reference_code VARCHAR(255),
    ADD COLUMN reason VARCHAR(1000);

ALTER TABLE scm_inv_service.serial_transaction
    ADD CONSTRAINT ck_serial_transaction_transformation_type
        CHECK (transformation_type IS NULL OR transformation_type IN ('REPLACE', 'SPLIT', 'MERGE')),
    ADD CONSTRAINT ck_serial_transaction_relation_type
        CHECK (relation_type IS NULL OR relation_type IN ('SOURCE', 'TARGET')),
    ADD CONSTRAINT ck_serial_transaction_transformation_complete
        CHECK (
            (transformation_id IS NULL AND transformation_type IS NULL
                AND relation_type IS NULL AND related_serial_id IS NULL)
            OR
            (transformation_id IS NOT NULL AND transformation_type IS NOT NULL
                AND relation_type IS NOT NULL AND related_serial_id IS NOT NULL)
        );

CREATE INDEX idx_serial_transaction_transformation
    ON scm_inv_service.serial_transaction
        (company_id, transformation_id, transformation_type);

CREATE INDEX idx_serial_transaction_related_serial
    ON scm_inv_service.serial_transaction
        (company_id, related_serial_id, create_date DESC, id DESC)
    WHERE related_serial_id IS NOT NULL;

CREATE UNIQUE INDEX uk_serial_transaction_transformation_edge
    ON scm_inv_service.serial_transaction (
        company_id, transformation_type, UPPER(BTRIM(reference_code)),
        serial_id, related_serial_id, relation_type
    )
    WHERE transformation_id IS NOT NULL AND reference_code IS NOT NULL;

COMMENT ON COLUMN scm_inv_service.serial_transaction.transformation_id IS
    'ID gom cac canh cua cung mot lan doi, tach hoac gop serial.';
COMMENT ON COLUMN scm_inv_service.serial_transaction.related_serial_id IS
    'Serial o dau con lai cua quan he nguon-dich.';
