-- Bo sung quy doi goc cho Item cu con thieu sau khi phase 1 da duoc trien khai.
-- ID am tach biet du lieu migration voi Snowflake ID duong cua ung dung.
WITH missing_base AS (
    SELECT i.*,
           ROW_NUMBER() OVER (ORDER BY i.company_id, i.id) AS row_number
    FROM scm_inv_service.item i
    WHERE i.unit IS NOT NULL
      AND UPPER(BTRIM(i.unit)) ~ '^[A-Z0-9]+$'
      AND NOT EXISTS (
          SELECT 1
          FROM scm_inv_service.item_exchange ie
          WHERE ie.company_id = i.company_id
            AND ie.item_id = i.id
            AND UPPER(BTRIM(ie.from_unit)) = UPPER(BTRIM(i.unit))
            AND UPPER(BTRIM(ie.to_unit)) = UPPER(BTRIM(i.unit))
      )
), exchange_id_seed AS (
    SELECT LEAST(COALESCE(MIN(id), 0), 0) - 1 AS first_id
    FROM scm_inv_service.item_exchange
)
INSERT INTO scm_inv_service.item_exchange (
    id, company_id, item_id, rate, quantity_step, from_unit, to_unit, lock,
    version, status, create_by, create_date, update_by, modified_date
)
SELECT seed.first_id - missing.row_number + 1,
       missing.company_id,
       missing.id,
       1::NUMERIC(38,12),
       CASE WHEN COALESCE(missing.serial_required, FALSE)
            THEN 1::NUMERIC(38,12)
            ELSE 0.000000000001::NUMERIC(38,12)
       END,
       UPPER(BTRIM(missing.unit)),
       UPPER(BTRIM(missing.unit)),
       TRUE,
       0,
       1,
       'DATA_MIGRATION',
       NOW(),
       'DATA_MIGRATION',
       NOW()
FROM missing_base missing
CROSS JOIN exchange_id_seed seed;

-- Chi tao snapshot nen khi quy doi chua co lich su de khong ghi trung.
WITH missing_history AS (
    SELECT ie.*,
           ROW_NUMBER() OVER (ORDER BY ie.company_id, ie.item_id, ie.id) AS row_number
    FROM scm_inv_service.item_exchange ie
    WHERE NOT EXISTS (
        SELECT 1
        FROM scm_inv_service.item_exchange_history history
        WHERE history.company_id = ie.company_id
          AND history.item_exchange_id = ie.id
    )
), history_id_seed AS (
    SELECT LEAST(COALESCE(MIN(id), 0), 0) - 1 AS first_id
    FROM scm_inv_service.item_exchange_history
)
INSERT INTO scm_inv_service.item_exchange_history (
    id, company_id, item_exchange_id, item_id, rate, quantity_step,
    from_unit, to_unit, lock, change_source, version, status,
    create_by, create_date, update_by, modified_date
)
SELECT seed.first_id - missing.row_number + 1,
       missing.company_id,
       missing.id,
       missing.item_id,
       missing.rate,
       missing.quantity_step,
       missing.from_unit,
       missing.to_unit,
       COALESCE(missing.lock, FALSE),
       'DATA_MIGRATION',
       0,
       COALESCE(missing.status, 1),
       'DATA_MIGRATION',
       NOW(),
       'DATA_MIGRATION',
       NOW()
FROM missing_history missing
CROSS JOIN history_id_seed seed;
