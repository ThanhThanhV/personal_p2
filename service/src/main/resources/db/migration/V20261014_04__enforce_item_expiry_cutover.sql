-- Chạy backfill HSD theo company/checkpoint trước migration này trên DB đang có dữ liệu.
-- Riêng Item.expiry_policy_version cho phép NULL (runtime hiểu là 1, chuẩn hóa khi cập nhật).
-- Flyway kiểm tra cấu hình/snapshot; không đoán policy của phiếu cũ.
-- NSX/HSD của lot_master và lot_catalog vẫn nullable cho hàng không quản lý HSD.
SET LOCAL lock_timeout = '5s';

CREATE OR REPLACE FUNCTION pg_temp.expiry_cutover_positive_integer(value JSONB, ceiling NUMERIC)
RETURNS BOOLEAN LANGUAGE SQL IMMUTABLE AS $function$
    SELECT CASE WHEN JSONB_TYPEOF(value) = 'number' AND value #>> '{}' ~ '^[1-9][0-9]*$'
                THEN (value #>> '{}')::NUMERIC BETWEEN 1 AND ceiling ELSE FALSE END
$function$;

-- Cùng công thức ngày lịch và biên cuối ngày với ReceiptExpiryPolicy; không tính lại dữ liệu.
CREATE OR REPLACE FUNCTION pg_temp.expiry_cutover_dates_valid(
    policy JSONB, trans_date TIMESTAMPTZ, manufactured_at TIMESTAMPTZ, expired_at TIMESTAMPTZ)
RETURNS BOOLEAN LANGUAGE plpgsql AS $function$
DECLARE
    base_date DATE;
    recorded_date TIMESTAMPTZ;
BEGIN
    IF policy -> 'transactionDate' IS NOT NULL AND policy -> 'transactionDate' <> 'null'::JSONB THEN
        IF JSONB_TYPEOF(policy -> 'transactionDate') <> 'string'
           OR policy ->> 'transactionDate' !~ '^[+-]?[0-9]{4,9}-[0-9]{2}-[0-9]{2}T.*(Z|[+-][0-9]{2}:[0-9]{2})$' THEN
            RETURN FALSE;
        END IF;
        recorded_date := (policy ->> 'transactionDate')::TIMESTAMPTZ;
        IF NOT ISFINITE(recorded_date) OR recorded_date IS DISTINCT FROM trans_date THEN RETURN FALSE; END IF;
    END IF;
    IF policy -> 'managed' = 'false'::JSONB THEN RETURN TRUE; END IF;
    IF expired_at IS NULL OR NOT ISFINITE(expired_at) THEN RETURN FALSE; END IF;
    IF policy ->> 'method' = 'MANUAL' THEN RETURN TRUE; END IF;
    IF NOT pg_temp.expiry_cutover_positive_integer(policy -> 'days', 2147483647) THEN RETURN FALSE; END IF;
    base_date := (CASE WHEN policy ->> 'method' = 'MANUFACTURE_DATE'
                      THEN manufactured_at ELSE trans_date END AT TIME ZONE 'Asia/Ho_Chi_Minh')::DATE;
    RETURN COALESCE(expired_at = ((base_date + (policy ->> 'days')::INTEGER + 1)::TIMESTAMP
                                 AT TIME ZONE 'Asia/Ho_Chi_Minh'), FALSE);
EXCEPTION WHEN invalid_datetime_format OR datetime_field_overflow OR numeric_value_out_of_range THEN
    RETURN FALSE;
END
$function$;

DO $cutover$
BEGIN
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.inv_transaction t
        LEFT JOIN scm_inv_service.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
        WHERE h.id IS NULL
    ) THEN
        RAISE EXCEPTION 'HSD cutover: transaction mất header/tenant. Xử lý preflight trước khi triển khai';
    END IF;
    IF EXISTS (
        SELECT 1 FROM scm_inv_service.item i
        WHERE i.expiry_managed IS NULL OR i.expiry_policy_version <= 0
           OR (i.expiry_managed IS FALSE AND (i.expiry_calculation_method IS NOT NULL OR i.expiry_days IS NOT NULL))
           OR (i.expiry_managed IS TRUE AND NOT COALESCE(
               (i.expiry_calculation_method = 'MANUAL' AND i.expiry_days IS NULL)
               OR (i.expiry_calculation_method IN ('MANUFACTURE_DATE', 'TRANSACTION_DATE') AND i.expiry_days > 0), FALSE))
           OR (i.expiry_policy_version IS NOT NULL AND NOT EXISTS (
               SELECT 1 FROM scm_inv_service.item_expiry_policy_history h
               WHERE h.company_id = i.company_id AND h.item_id = i.id
                 AND h.policy_version = i.expiry_policy_version
                 AND h.expiry_managed IS NOT DISTINCT FROM i.expiry_managed
                 AND h.expiry_calculation_method IS NOT DISTINCT FROM i.expiry_calculation_method
                 AND h.expiry_days IS NOT DISTINCT FROM i.expiry_days))
           OR EXISTS (
               SELECT 1 FROM scm_inv_service.item_expiry_policy_history h
               WHERE h.company_id = i.company_id AND h.item_id = i.id
                 AND h.policy_version > i.expiry_policy_version)
    ) THEN
        RAISE EXCEPTION 'HSD cutover: Item/config/history chưa chuẩn hóa. Chạy preflight và backfill trước khi triển khai';
    END IF;

    IF EXISTS (
        WITH receipts AS (
            SELECT t.item_id, h.trans_date, t.manufactured_at, t.expired_at, i.id AS existing_item_id,
                   COALESCE(NULLIF(BTRIM(t.data), '')::JSONB, '{}'::JSONB) AS document_data
            FROM scm_inv_service.inv_transaction t
            JOIN scm_inv_service.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
            LEFT JOIN scm_inv_service.item i ON i.company_id = t.company_id AND i.id = t.item_id
            WHERE h.transaction = 'GR' AND h.status IN (1, 2)
              AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL'
        ), inspected AS (
            SELECT *, document_data -> 'expiryPolicy' AS policy FROM receipts
        )
        SELECT 1 FROM inspected
        WHERE existing_item_id IS NULL OR NOT COALESCE(
            JSONB_TYPEOF(document_data) = 'object' AND JSONB_TYPEOF(policy) = 'object'
            AND JSONB_TYPEOF(policy -> 'itemId') = 'number' AND policy ->> 'itemId' = item_id::TEXT
            AND policy ->> 'timezone' = 'Asia/Ho_Chi_Minh'
            AND JSONB_TYPEOF(policy -> 'frozen') = 'boolean'
            AND policy -> 'frozen' = 'true'::JSONB
            AND (
                (JSONB_TYPEOF(policy -> 'schemaVersion') = 'number'
                 AND policy ->> 'schemaVersion' = '2' AND policy ->> 'kind' = 'LEGACY_PRESERVED'
                 AND policy -> 'frozen' = 'true'::JSONB
                 AND policy ->> 'migrationId' = 'ITEM_EXPIRY_CUTOVER_V1'
                 AND NOT (policy ?| ARRAY['managed', 'method', 'days', 'policyVersion']))
                OR (
                    JSONB_TYPEOF(policy -> 'schemaVersion') = 'number'
                    AND ((policy ->> 'schemaVersion' = '1' AND NOT (policy ? 'kind'))
                     OR (policy ->> 'schemaVersion' = '2' AND policy ->> 'kind' = 'ITEM_POLICY'
                         AND policy ? 'transactionDate'))
                    AND pg_temp.expiry_cutover_positive_integer(policy -> 'policyVersion', 9223372036854775807)
                    AND JSONB_TYPEOF(policy -> 'managed') = 'boolean'
                    AND pg_temp.expiry_cutover_dates_valid(policy, trans_date, manufactured_at, expired_at)
                    AND (
                        (policy -> 'managed' = 'false'::JSONB
                         AND COALESCE(policy -> 'method', 'null'::JSONB) = 'null'::JSONB
                         AND COALESCE(policy -> 'days', 'null'::JSONB) = 'null'::JSONB)
                        OR (policy -> 'managed' = 'true'::JSONB AND (
                            (policy ->> 'method' = 'MANUAL'
                             AND COALESCE(policy -> 'days', 'null'::JSONB) = 'null'::JSONB)
                            OR (policy ->> 'method' IN ('MANUFACTURE_DATE', 'TRANSACTION_DATE')
                                AND pg_temp.expiry_cutover_positive_integer(policy -> 'days', 2147483647))))
                    )
                )
            ), FALSE)
    ) THEN
        RAISE EXCEPTION 'HSD cutover: snapshot GR PENDING/APPROVED thiếu hoặc sai. Chuẩn hóa phiếu cũ trước khi triển khai';
    END IF;
END
$cutover$;

ALTER TABLE scm_inv_service.item
    ALTER COLUMN expiry_managed SET DEFAULT FALSE,
    ALTER COLUMN expiry_managed SET NOT NULL,
    ALTER COLUMN expiry_policy_version SET DEFAULT 1,
    ALTER COLUMN expiry_policy_version DROP NOT NULL;

-- V2 được tạo trước cột NSX: rebuild/merge phải có cùng dữ liệu ngày với master.
ALTER TABLE IF EXISTS scm_inv_service.lot_master_v2
    ADD COLUMN IF NOT EXISTS manufactured_at TIMESTAMPTZ;
