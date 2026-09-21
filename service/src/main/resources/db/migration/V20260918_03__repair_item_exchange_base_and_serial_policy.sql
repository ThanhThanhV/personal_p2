-- Sua bat bien cau hinh bi bo sot boi migration 01/02.
-- Khong thay doi rate, khong suy ra snapshot giao dich cu tu cau hinh hien tai.
-- Chi sua base identity hop le (rate=1) va chinh sach so luong nguyen cua Item serial.
-- Moi rule thay doi co snapshot DATA_MIGRATION trong cung transaction Flyway.
WITH changed AS (
    UPDATE scm_inv_service.item_exchange e
    SET whole_quantity_only = CASE WHEN COALESCE(i.serial_required, FALSE) THEN TRUE ELSE e.whole_quantity_only END,
        lock = CASE WHEN e.from_unit = UPPER(BTRIM(i.unit))
                          AND e.to_unit = UPPER(BTRIM(i.unit)) AND e.rate = 1
                    THEN TRUE ELSE e.lock END,
        status = CASE WHEN e.from_unit = UPPER(BTRIM(i.unit))
                            AND e.to_unit = UPPER(BTRIM(i.unit)) AND e.rate = 1
                      THEN 1 ELSE e.status END,
        version = COALESCE(e.version, 0) + 1,
        update_by = 'DATA_MIGRATION',
        modified_date = NOW()
    FROM scm_inv_service.item i
    WHERE i.company_id = e.company_id AND i.id = e.item_id
      AND (
          (COALESCE(i.serial_required, FALSE) AND e.whole_quantity_only IS DISTINCT FROM TRUE)
          OR (e.from_unit = UPPER(BTRIM(i.unit)) AND e.to_unit = UPPER(BTRIM(i.unit)) AND e.rate = 1
              AND (e.lock IS DISTINCT FROM TRUE OR e.status IS DISTINCT FROM 1))
      )
    RETURNING e.*
), numbered AS (
    SELECT changed.*, ROW_NUMBER() OVER (ORDER BY company_id, item_id, id) AS row_number
    FROM changed
), seed AS (
    SELECT LEAST(COALESCE(MIN(id), 0), 0) - 1 AS first_id
    FROM scm_inv_service.item_exchange_history
)
INSERT INTO scm_inv_service.item_exchange_history (
    id, company_id, item_exchange_id, item_id, rate, whole_quantity_only,
    from_unit, to_unit, lock, change_source, version, status,
    create_by, create_date, update_by, modified_date
)
SELECT seed.first_id - numbered.row_number + 1, numbered.company_id, numbered.id, numbered.item_id,
       numbered.rate, numbered.whole_quantity_only, numbered.from_unit, numbered.to_unit,
       COALESCE(numbered.lock, FALSE), 'DATA_MIGRATION', 0, numbered.status,
       'DATA_MIGRATION', NOW(), 'DATA_MIGRATION', NOW()
FROM numbered CROSS JOIN seed;
