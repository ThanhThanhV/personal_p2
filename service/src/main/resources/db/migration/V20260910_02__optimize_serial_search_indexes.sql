-- Ho tro tim gan dung ma serial bang LIKE '%keyword%' ma khong quet toan bang.
-- pg_trgm chi ap dung cho cac cot ma chinh; cac chieu kho loc bang ID va B-tree.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS idx_serial_code_trgm
    ON scm_inv_service.serial
    USING gin (LOWER(serial_code) gin_trgm_ops)
    WHERE serial_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_serial_supplier_code_trgm
    ON scm_inv_service.serial
    USING gin (LOWER(supplier_serial_code) gin_trgm_ops)
    WHERE supplier_serial_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_serial_item_code_trgm
    ON scm_inv_service.serial
    USING gin (LOWER(item_code) gin_trgm_ops)
    WHERE item_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_inv_header_code_trgm
    ON scm_inv_service.inv_header
    USING gin (LOWER(code) gin_trgm_ops)
    WHERE code IS NOT NULL;

-- Ho tro danh sach mac dinh va bo loc trang thai ma khong can sort lai ca company.
CREATE INDEX IF NOT EXISTS idx_serial_company_created
    ON scm_inv_service.serial (company_id, create_date DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_serial_company_state_created
    ON scm_inv_service.serial (company_id, state, create_date DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_serial_company_source_state_created
    ON scm_inv_service.serial
        (company_id, source_type, state, create_date DESC, id DESC);
