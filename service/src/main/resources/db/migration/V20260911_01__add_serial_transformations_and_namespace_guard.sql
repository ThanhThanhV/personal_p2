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

-- Hai unique index rieng tung cot khong ngan duoc serial_code cua ban ghi A
-- trung supplier_serial_code cua ban ghi B. Migration dung neu du lieu cu dang
-- mo ho; khong tu dong doi ma vi ma serial la dinh danh vat ly can doi soat.
DO $$
DECLARE
    ambiguous_groups BIGINT;
BEGIN
    SELECT COUNT(*)
      INTO ambiguous_groups
      FROM scm_inv_service.serial internal_serial
      JOIN scm_inv_service.serial supplier_serial
        ON supplier_serial.company_id = internal_serial.company_id
       AND supplier_serial.id <> internal_serial.id
       AND UPPER(BTRIM(supplier_serial.supplier_serial_code)) =
           UPPER(BTRIM(internal_serial.serial_code))
     WHERE internal_serial.serial_code IS NOT NULL
       AND BTRIM(internal_serial.serial_code) <> ''
       AND supplier_serial.supplier_serial_code IS NOT NULL
       AND BTRIM(supplier_serial.supplier_serial_code) <> '';

    IF ambiguous_groups > 0 THEN
        RAISE EXCEPTION
            'Dung migration serial: co % cap ma mo ho giua serial_code va supplier_serial_code can doi soat',
            ambiguous_groups;
    END IF;
END $$;

CREATE OR REPLACE FUNCTION scm_inv_service.guard_serial_code_namespace()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    normalized_code TEXT;
BEGIN
    -- Khoa theo company + tung ma da sap xep. Hai request ghi cheo namespace
    -- cung mot ma se noi duoi nhau; khong dung PESSIMISTIC_WRITE cua JPA.
    FOR normalized_code IN
        SELECT DISTINCT code
          FROM (VALUES
              (UPPER(BTRIM(NEW.serial_code))),
              (UPPER(BTRIM(NEW.supplier_serial_code)))
          ) requested(code)
         WHERE code IS NOT NULL AND code <> ''
         ORDER BY code
    LOOP
        PERFORM pg_advisory_xact_lock(
            hashtextextended(NEW.company_id::TEXT || ':' || normalized_code, 0));
    END LOOP;

    IF EXISTS (
        SELECT 1
          FROM scm_inv_service.serial existing
         WHERE existing.company_id = NEW.company_id
           AND existing.id <> NEW.id
           AND (
               UPPER(BTRIM(existing.serial_code)) IN (
                   UPPER(BTRIM(NEW.serial_code)),
                   UPPER(BTRIM(NEW.supplier_serial_code)))
               OR UPPER(BTRIM(existing.supplier_serial_code)) IN (
                   UPPER(BTRIM(NEW.serial_code)),
                   UPPER(BTRIM(NEW.supplier_serial_code)))
           )
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '23505',
            MESSAGE = 'serial code is ambiguous across internal and supplier namespaces',
            CONSTRAINT = 'uk_serial_company_cross_namespace_code';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_serial_code_namespace
BEFORE INSERT OR UPDATE OF serial_code, supplier_serial_code, company_id
ON scm_inv_service.serial
FOR EACH ROW
EXECUTE FUNCTION scm_inv_service.guard_serial_code_namespace();

-- Reservation giam ton cung dung advisory lock voi REPLACE. Neu GI doc inventory
-- truoc nhung REPLACE thang khoa va commit truoc, trigger se thay master khong con
-- ACTIVE/inventory khong con va tu choi reservation cu thay vi de lai DRAFT mo coi.
CREATE OR REPLACE FUNCTION scm_inv_service.guard_serial_outbound_reservation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    header_transaction VARCHAR(255);
BEGIN
    IF NEW.state <> 'DRAFT' OR NEW.header_id IS NULL OR NEW.serial_id IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT header.transaction
      INTO header_transaction
      FROM scm_inv_service.inv_header header
     WHERE header.company_id = NEW.company_id
       AND header.id = NEW.header_id;

    IF header_transaction NOT IN ('GI', 'ADJ-OUT', 'TRANSFER') THEN
        RETURN NEW;
    END IF;

    PERFORM pg_advisory_xact_lock(
        hashtextextended(NEW.company_id::TEXT || ':' || NEW.serial_id::TEXT, 0));

    IF NOT EXISTS (
        SELECT 1
          FROM scm_inv_service.serial master
          JOIN scm_inv_service.serial_inventory inventory
            ON inventory.company_id = master.company_id
           AND inventory.serial_id = master.id
         WHERE master.company_id = NEW.company_id
           AND master.id = NEW.serial_id
           AND master.state = 'ACTIVE'
           AND inventory.state = 'AVAILABLE'
           AND inventory.quantity = 1
           AND inventory.item_id = NEW.item_id
           AND inventory.lot_id IS NOT DISTINCT FROM NEW.lot_id
           AND inventory.site_id IS NOT DISTINCT FROM NEW.site_id
           AND inventory.warehouse_id IS NOT DISTINCT FROM NEW.warehouse_id
           AND inventory.location_id IS NOT DISTINCT FROM NEW.location_id
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '23505',
            MESSAGE = 'serial inventory changed before reservation',
            CONSTRAINT = 'uk_serial_transaction_draft_reservation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_serial_outbound_reservation
BEFORE INSERT OR UPDATE OF state, serial_id, item_id, lot_id, site_id,
    warehouse_id, location_id
ON scm_inv_service.serial_transaction
FOR EACH ROW
EXECUTE FUNCTION scm_inv_service.guard_serial_outbound_reservation();

-- Mot reference_code chi thuoc mot transformation_id trong cung company/type.
-- Trigger cho phep nhieu canh cua cung nhom nhung chan retry tao nhom moi.
CREATE OR REPLACE FUNCTION scm_inv_service.guard_serial_transformation_reference()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    normalized_reference TEXT;
BEGIN
    IF NEW.transformation_id IS NULL OR NEW.reference_code IS NULL THEN
        RETURN NEW;
    END IF;
    normalized_reference := UPPER(BTRIM(NEW.reference_code));
    PERFORM pg_advisory_xact_lock(hashtextextended(
        NEW.company_id::TEXT || ':' || NEW.transformation_type || ':' || normalized_reference, 0));

    IF EXISTS (
        SELECT 1
          FROM scm_inv_service.serial_transaction existing
         WHERE existing.company_id = NEW.company_id
           AND existing.transformation_type = NEW.transformation_type
           AND UPPER(BTRIM(existing.reference_code)) = normalized_reference
           AND existing.transformation_id <> NEW.transformation_id
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '23505',
            MESSAGE = 'serial transformation reference already exists',
            CONSTRAINT = 'uk_serial_transformation_reference';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_serial_transformation_reference
BEFORE INSERT OR UPDATE OF transformation_id, transformation_type, reference_code
ON scm_inv_service.serial_transaction
FOR EACH ROW
EXECUTE FUNCTION scm_inv_service.guard_serial_transformation_reference();
