-- Một công ty chỉ dùng một cấp giá: mọi site_id = 0 (COMPANY) hoặc mọi site_id > 0 (SITE).
-- Không lọc status/type/item_id: tồn cũ/inactive cũng không được đứng chung hai cấp.
-- UNIQUE(company_id, site_id, item_id) hiện hữu chỉ chặn trùng cùng bucket, không chặn hai cấp.
-- EXCLUDE bảo vệ cả hai transaction INSERT/UPDATE đồng thời; không dùng trigger SELECT từng dòng.
-- Không tự xóa/gộp/chuyển tồn cũ. Dữ liệu vi phạm phải được đối soát trước khi chạy migration.
SET LOCAL lock_timeout = '5s';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM scm_inv_service.item_site
               WHERE company_id IS NULL OR item_id IS NULL OR site_id IS NULL OR site_id < 0) THEN
        RAISE EXCEPTION 'item_site: thieu company/item/site hoac site_id am. Doi soat du lieu truoc trien khai.';
    END IF;

    IF EXISTS (SELECT 1 FROM scm_inv_service.item_site GROUP BY company_id
               HAVING BOOL_OR(site_id = 0) AND BOOL_OR(site_id <> 0)) THEN
        RAISE EXCEPTION 'item_site: dang ton tai dong thoi cap COMPANY va SITE trong cung cong ty. Doi soat du lieu truoc trien khai.';
    END IF;
END $$;

ALTER TABLE scm_inv_service.item_site
    ADD CONSTRAINT ck_item_site_pricing_identity
        CHECK (company_id IS NOT NULL AND item_id IS NOT NULL AND site_id IS NOT NULL AND site_id >= 0),
    ADD CONSTRAINT ex_item_site_company_pricing_scope
        -- Dùng range_ops có sẵn của PostgreSQL, không yêu cầu cài extension btree_gist.
        -- Điểm [company_id,company_id] chỉ giao nhau (&&) khi cùng công ty; NUMRANGE
        -- không cộng 1 vào BIGINT nên không tràn với company_id lớn nhất.
        -- Hai cấp [0,1) và [1,2) chỉ liền kề (-|-) khi khác cấp. Cùng cấp không liền kề,
        -- nên vẫn cho nhiều item/site/status/type; khác cấp + cùng company sẽ bị loại trừ.
        EXCLUDE USING gist ((numrange(company_id::numeric, company_id::numeric, '[]')) WITH &&,
                            (CASE WHEN site_id = 0 THEN int4range(0, 1, '[)')
                                  ELSE int4range(1, 2, '[)') END) WITH -|-);
