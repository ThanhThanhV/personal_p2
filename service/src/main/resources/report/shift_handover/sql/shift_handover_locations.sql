/** Giai đoạn 2: thay bằng WarehouseLocationSharedService.resolveHierarchy; không thực thi SQL này.
-- Cây vị trí bổ sung Zone/Rack/Cell cho các kho xuất hiện trên trang bàn giao.
-- Lấy một batch, không query mỗi dòng/mỗi cha. companyId và warehouseIds ràng buộc cùng kho/tenant.
-- Không lọc status của danh mục: vị trí ngừng dùng vẫn có thể thuộc giao dịch lịch sử.
-- Java đi ngược parent_id, phát hiện chu trình bằng Set ID; thiếu cha giữ thông tin đã tìm được.
-- Ví dụ BIN B → RACK R → ZONE Z: cell=B.name, rack=R.name, zone=Z.name.
-- Kho khác có mã vị trí giống nhau vẫn không được ghép vì khóa dùng ID+cùng warehouse_id.
SELECT id, warehouse_id, parent_id, code, name, type
FROM {schema}.warehouse_location
WHERE company_id = :companyId AND warehouse_id IN (:warehouseIds)

*/
