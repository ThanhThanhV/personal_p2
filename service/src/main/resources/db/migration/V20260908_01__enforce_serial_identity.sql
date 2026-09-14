-- Ma serial la dinh danh duy nhat trong company, khong phu thuoc nguon hay trang thai.
-- Giu nguyen du lieu cu de doi soat thu cong. Migration se dung thay vi tu dong xoa
-- hoac gop cac dinh danh bi trung.

UPDATE scm_inv_service.serial
SET serial_code = UPPER(BTRIM(supplier_serial_code))
WHERE supplier_serial_code IS NOT NULL
  AND BTRIM(supplier_serial_code) <> ''
  AND (
      serial_code IS NULL
      OR BTRIM(serial_code) = ''
      OR UPPER(BTRIM(serial_code)) IN ('SERIAL_XXXXXXXX', 'PENDING IMPORT FROM SUPPLIER')
  );

UPDATE scm_inv_service.serial
SET serial_code = NULL
WHERE serial_code IS NOT NULL
  AND UPPER(BTRIM(serial_code)) IN ('SERIAL_XXXXXXXX', 'PENDING IMPORT FROM SUPPLIER');

DO $$
DECLARE
    duplicate_groups BIGINT;
BEGIN
    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.serial
        WHERE company_id IS NULL
    ) OR EXISTS (
        SELECT 1
        FROM scm_inv_service.serial_inventory
        WHERE company_id IS NULL
    ) OR EXISTS (
        SELECT 1
        FROM scm_inv_service.inv_transaction_serial
        WHERE company_id IS NULL
    ) THEN
        RAISE EXCEPTION
            'Dung migration serial: company_id phai co du lieu trong serial, serial_inventory va inv_transaction_serial';
    END IF;

    SELECT COUNT(*)
    INTO duplicate_groups
    FROM (
        SELECT company_id, UPPER(BTRIM(serial_code))
        FROM scm_inv_service.serial
        WHERE serial_code IS NOT NULL
          AND BTRIM(serial_code) <> ''
        GROUP BY company_id, UPPER(BTRIM(serial_code))
        HAVING COUNT(*) > 1
    ) duplicated_serials;

    IF duplicate_groups > 0 THEN
        RAISE EXCEPTION
            'Dung migration serial: co % nhom ma serial bi trung trong company can doi soat',
            duplicate_groups;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.serial
        WHERE serial_code IS NOT NULL
          AND BTRIM(serial_code) <> ''
          AND BTRIM(serial_code) !~ '^[A-Za-z0-9._-]+$'
    ) THEN
        RAISE EXCEPTION
            'Dung migration serial: ma serial chi duoc gom chu cai khong dau, chu so, dau cham, gach duoi va gach ngang';
    END IF;
END $$;

ALTER TABLE scm_inv_service.serial
    ALTER COLUMN company_id SET NOT NULL;
ALTER TABLE scm_inv_service.serial_inventory
    ALTER COLUMN company_id SET NOT NULL;
ALTER TABLE scm_inv_service.inv_transaction_serial
    ALTER COLUMN company_id SET NOT NULL;

ALTER TABLE scm_inv_service.serial
    ADD CONSTRAINT ck_serial_code_not_placeholder
    CHECK (
        serial_code IS NULL
        OR (
            BTRIM(serial_code) <> ''
            AND BTRIM(serial_code) ~ '^[A-Za-z0-9._-]+$'
            AND UPPER(BTRIM(serial_code)) NOT IN (
                'SERIAL_XXXXXXXX',
                'PENDING IMPORT FROM SUPPLIER'
            )
        )
    );

CREATE UNIQUE INDEX uk_serial_company_normalized_code
    ON scm_inv_service.serial (company_id, UPPER(BTRIM(serial_code)))
    WHERE serial_code IS NOT NULL AND BTRIM(serial_code) <> '';
