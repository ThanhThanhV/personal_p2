-- API chọn nhiều cấp: warehouseIds=[W1,W2] lấy ZONE của cả hai kho.
-- zoneIds=[Z1,Z2] lấy RACK thuộc hai khu; rackIds=[K1,K2] lấy ROW thuộc hai kệ.
-- Duyệt tổ tiên thay vì giả định cha trực tiếp; chỉ nối trong cùng company và kho.
-- UNION loại cặp lặp để chu trình không làm query vô hạn. Không tạo/sửa danh mục.
WITH RECURSIVE ancestors(location_id, ancestor_id, warehouse_id) AS (
    SELECT id, id, warehouse_id FROM {schema}.warehouse_location WHERE company_id = :companyId
    UNION
    SELECT a.location_id, p.id, a.warehouse_id FROM ancestors a
    JOIN {schema}.warehouse_location n ON n.id = a.ancestor_id
        AND n.company_id = :companyId AND n.warehouse_id = a.warehouse_id
    JOIN {schema}.warehouse_location p ON p.id = n.parent_id
        AND p.company_id = :companyId AND p.warehouse_id = a.warehouse_id
), filtered AS (
    SELECT l.id, l.code, l.name, :level type, l.warehouse_id,
        w.code warehouse_code, w.name warehouse_name, l.parent_id, p.code parent_code, l.status
    FROM {schema}.warehouse_location l
    JOIN {schema}.warehouse w ON w.id = l.warehouse_id AND w.company_id = :companyId
    LEFT JOIN {schema}.warehouse_location p ON p.id = l.parent_id
        AND p.company_id = :companyId AND p.warehouse_id = l.warehouse_id
    WHERE l.company_id = :companyId
        AND (UPPER(TRIM(l.type)) = :level OR (:level = 'ROW' AND UPPER(TRIM(l.type)) IN ('CELL', 'BIN')))
        AND (-1 IN (:siteIds) OR w.site_id IN (:siteIds))
        AND ('#' IN (:siteCodes) OR EXISTS (SELECT 1 FROM {schema}.site s
            WHERE s.id = w.site_id AND s.company_id = :companyId AND UPPER(s.code) IN (:siteCodes)))
        AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
        AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
        AND ((-1 IN (:zoneIds) AND '#' IN (:zoneCodes)) OR EXISTS (
            SELECT 1 FROM ancestors a JOIN {schema}.warehouse_location z ON z.id = a.ancestor_id
                AND z.company_id = :companyId AND z.warehouse_id = a.warehouse_id
            WHERE a.location_id = l.id AND UPPER(TRIM(z.type)) = 'ZONE'
                AND (-1 IN (:zoneIds) OR z.id IN (:zoneIds))
                AND ('#' IN (:zoneCodes) OR UPPER(z.code) IN (:zoneCodes))))
        AND ((-1 IN (:rackIds) AND '#' IN (:rackCodes)) OR EXISTS (
            SELECT 1 FROM ancestors a JOIN {schema}.warehouse_location r ON r.id = a.ancestor_id
                AND r.company_id = :companyId AND r.warehouse_id = a.warehouse_id
            WHERE a.location_id = l.id AND UPPER(TRIM(r.type)) = 'RACK'
                AND (-1 IN (:rackIds) OR r.id IN (:rackIds))
                AND ('#' IN (:rackCodes) OR UPPER(r.code) IN (:rackCodes))))
        AND (CAST(:status AS integer) IS NULL OR l.status = CAST(:status AS integer))
        AND LOWER(CONCAT_WS(' ', l.code, l.name)) LIKE :keyword
), totals AS (SELECT COUNT(*) total_elements FROM filtered),
paged AS (SELECT * FROM filtered ORDER BY warehouse_code, code, id LIMIT :limit OFFSET :offset)
-- Trang vượt dữ liệu vẫn có total_elements; không sinh option ID=0 cho trang rỗng.
SELECT p.*, t.total_elements FROM totals t LEFT JOIN paged p ON TRUE
ORDER BY p.warehouse_code, p.code, p.id
