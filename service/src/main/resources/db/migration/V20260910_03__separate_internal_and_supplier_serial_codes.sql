-- serial_code la ma noi bo do MD GenCode cap; supplier_serial_code la ma vat ly
-- do nha cung cap/nguoi dung cung cap. Hai cot co vong doi doc lap va khong ghi de nhau.
-- Du lieu legacy co the dang luu cung mot gia tri o ca hai cot, migration nay giu nguyen
-- de khong lam mat kha nang doi soat.

DO $$
DECLARE
    duplicate_groups BIGINT;
BEGIN
    SELECT COUNT(*)
    INTO duplicate_groups
    FROM (
        SELECT company_id, UPPER(BTRIM(supplier_serial_code))
        FROM scm_inv_service.serial
        WHERE supplier_serial_code IS NOT NULL
          AND BTRIM(supplier_serial_code) <> ''
        GROUP BY company_id, UPPER(BTRIM(supplier_serial_code))
        HAVING COUNT(*) > 1
    ) duplicated_supplier_serials;

    IF duplicate_groups > 0 THEN
        RAISE EXCEPTION
            'Dung migration serial: co % nhom ma serial nha cung cap bi trung trong company can doi soat',
            duplicate_groups;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM scm_inv_service.serial
        WHERE supplier_serial_code IS NOT NULL
          AND (
              BTRIM(supplier_serial_code) = ''
              OR BTRIM(supplier_serial_code) !~ '^[A-Za-z0-9._-]+$'
          )
    ) THEN
        RAISE EXCEPTION
            'Dung migration serial: ma serial nha cung cap chi gom chu cai khong dau, chu so, dau cham, gach duoi va gach ngang';
    END IF;
END $$;

ALTER TABLE scm_inv_service.serial
    ADD CONSTRAINT ck_supplier_serial_code_format
    CHECK (
        supplier_serial_code IS NULL
        OR (
            BTRIM(supplier_serial_code) <> ''
            AND BTRIM(supplier_serial_code) ~ '^[A-Za-z0-9._-]+$'
        )
    );

CREATE UNIQUE INDEX uk_serial_company_normalized_supplier_code
    ON scm_inv_service.serial (company_id, UPPER(BTRIM(supplier_serial_code)))
    WHERE supplier_serial_code IS NOT NULL AND BTRIM(supplier_serial_code) <> '';

COMMENT ON COLUMN scm_inv_service.serial.serial_code IS
    'Ma serial noi bo bat bien, duoc he thong cap qua MD GenCode key SERIAL cho ban ghi moi.';

COMMENT ON COLUMN scm_inv_service.serial.supplier_serial_code IS
    'Ma serial vat ly cua nha cung cap/nguoi dung; co the null va khong ghi de ma noi bo.';
