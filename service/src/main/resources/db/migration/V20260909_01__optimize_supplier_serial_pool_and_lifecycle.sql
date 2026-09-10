-- Tang toc lay pool supplier chua claim va doc timeline serial theo company.
-- Hai index nay phuc vu truy van tang truong lon, khong thay doi du lieu hien co.

CREATE INDEX IF NOT EXISTS idx_serial_supplier_unclaimed_pool
    ON scm_inv_service.serial (company_id, item_id, create_date, id)
    WHERE source_type = 'supplier'
      AND state = 'DRAFT'
      AND source_transaction_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_inv_transaction_serial_lifecycle
    ON scm_inv_service.inv_transaction_serial
        (company_id, serial_id, create_date DESC, id DESC);
