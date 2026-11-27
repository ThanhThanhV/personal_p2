-- Bang cau hinh tham chieu chung tu nguon theo loai giao dich va cap do WMS profile
CREATE TABLE IF NOT EXISTS scm_inv_service.wms_transaction_ref_config
(
    id               BIGINT PRIMARY KEY,
    company_id       BIGINT NOT NULL,
    wms_config_id    BIGINT NOT NULL,
    category_type    VARCHAR(50) NOT NULL,
    trans_code       VARCHAR(50) NOT NULL,
    trans_name       VARCHAR(255),
    ref_sources      VARCHAR(255) NOT NULL DEFAULT '',
    status           INTEGER NOT NULL DEFAULT 1,
    create_by        VARCHAR(50),
    create_date      TIMESTAMPTZ,
    update_by        VARCHAR(50),
    update_date      TIMESTAMPTZ,

    CONSTRAINT uk_wms_tx_ref_config UNIQUE (company_id, wms_config_id, category_type, trans_code)
);

CREATE INDEX IF NOT EXISTS idx_wms_tx_ref_config
    ON scm_inv_service.wms_transaction_ref_config (company_id, wms_config_id, category_type);

COMMENT ON TABLE scm_inv_service.wms_transaction_ref_config
    IS 'Bang cau hinh tham chieu chung tu nguon theo loai giao dich va cap do WMS profile';
COMMENT ON COLUMN scm_inv_service.wms_transaction_ref_config.wms_config_id
    IS 'ID ban ghi config cua profile WMS 3 tang';
COMMENT ON COLUMN scm_inv_service.wms_transaction_ref_config.category_type
    IS 'Phan he chuc nang: EXPORT (Xuat kho), IMPORT (Nhap kho)...';
COMMENT ON COLUMN scm_inv_service.wms_transaction_ref_config.trans_code
    IS 'Ma loai giao dich: GI-SO, GI-MATERIAL, GR-PO...';
COMMENT ON COLUMN scm_inv_service.wms_transaction_ref_config.ref_sources
    IS 'Chuoi ma nguon tham chieu cach nhau bang dau phay: DO, REQ_GI, PICKING, MRP...';

