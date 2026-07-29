# WMS inventory flow

Tài liệu này mô tả trạng thái đã được rà soát ngày 28/07/2026 cho tồn kho logic, tồn vật lý theo vị trí và lịch sử biến động.

> Kiến trúc đích mới hơn về việc tách hoàn toàn tồn cấp kho và tồn vị trí được chốt tại [WMS_INVENTORY_SEPARATION_BACKLOG_2026-07-29.md](WMS_INVENTORY_SEPARATION_BACKLOG_2026-07-29.md). Nội dung bên dưới là snapshot hiện trạng cũ; không dùng quy tắc `item_warehouse` theo vị trí làm thiết kế đích.

## 1. Nguyên tắc dữ liệu

- `item_warehouse` là tồn chính thức theo kho hoặc vị trí:
  - Cấp kho: `location_id IS NULL`.
  - Cấp vị trí: có đồng thời `warehouse_id` và `location_id`.
  - Hai cấp được tổng hợp độc lập, không cộng bản ghi vị trí vào bản ghi kho.
- `item_location` là tồn vật lý tại vị trí lá và lô cụ thể. Bảng này chỉ thay đổi khi hàng thực sự di chuyển hoặc rời kho.
- `item_warehouse_allocation` giữ tồn logic cho yêu cầu/chứng từ; việc giữ tồn không tự động làm thay đổi `item_location`.
- `item_location_history` ghi lại mọi biến động vật lý. ID history do `@IdSnowflake` sinh, không gán thủ công trước khi persist.

## 2. Luồng inbound

1. GR ghi nhận tồn chính thức tại `item_warehouse`, lot và `item_site`.
2. Put-away tới vị trí lá tạo/cập nhật `item_location`.
3. Put-away khác vị trí ghi hai history: `DECREASE` nguồn và `INCREASE` đích.
4. Put-away tại chỗ chỉ tạo tồn vật lý nếu chưa tồn tại; nếu tồn đã được GR ghi nhận tại đúng vị trí thì là no-op.
5. Hủy GR giảm lại tồn vị trí khi warehouse logistics được bật và nghiệp vụ cho phép hủy.

## 3. Luồng outbound REQ-GI và GI

### Tạo và release REQ-GI

- Allocation giữ tồn tại `item_warehouse`.
- Không giảm `item_location` vì chưa có di chuyển vật lý.

### Picking

- `MOVE_TO_STAGING`: giảm vị trí nguồn, tăng staging và ghi hai history.
- `CONFIRM_ONLY`: chỉ ghi execution; chưa thay đổi `item_location`.
- Khi tạo task line, `from_location_code` hoặc `from_location_id` đều được chấp nhận; nếu truyền code, backend resolve và luôn lưu `from_location_id`. Nếu truyền cả hai thì chúng phải cùng một vị trí.
- Payload chọn vị trí khi tạo Picking từ REQ-GI cũng nhận một trong `from_location_code` hoặc `from_location_id` và kiểm tra vị trí thuộc đúng kho của dòng request.
- Picking từ REQ-GI có thể tồn tại trước GI nên `inv_header_id`, `inv_transaction_id`, `lot_transaction_id` được để `NULL` cho tới khi có liên kết GI chắc chắn. `ref_header_code/ref_id` vẫn giữ tham chiếu REQ-GI.

### Post GI

1. Calculation cập nhật tồn chính thức `item_warehouse`, lot và `item_site`.
2. Dispatch giảm `item_location` tại staging (`MOVE_TO_STAGING`) hoặc nguồn (`CONFIRM_ONLY`).
3. Dispatch ghi history với mã GI và transaction GI lấy từ `WmsPickingIssueLink` hoặc execution trực tiếp.
4. `completeRequestGI` là nơi duy nhất cộng `issued_quantity` cho picking từ REQ-GI:
   - Chưa đủ: `PARTIALLY_ISSUED`.
   - Đủ: `ISSUED`.
   - Giá trị được tính lại từ tổng issue-link active của execution, không cộng tiếp vào snapshot cũ, nên gọi lại vẫn idempotent.
5. Execution code và fulfillment phải theo cùng trạng thái với execution.

Không được cộng `issued_quantity` trong cả movement service và completion service vì sẽ ghi nhận xuất hai lần.

### Hủy

- GI trực tiếp đã chuyển staging nhưng chưa post: hoàn staging về nguồn và ghi history đảo chiều.
- GI lấy từ REQ-GI chỉ hủy claim/issue-link của GI; lượng đã picking vẫn ở staging hoặc vẫn được giữ tại nguồn với `CONFIRM_ONLY` để GI khác của cùng request tiếp tục sử dụng.
- `CONFIRM_ONLY` chưa di chuyển vật lý nên không tạo movement hoàn.
- GI đã post không đi qua nhánh hủy picking chưa xuất.

## 4. Luồng transfer

- Movement nguồn/đích cập nhật hai `item_location` và hai history trong cùng transaction.
- Khi put-back, nguồn/đích và source/target lot transaction được đảo tương ứng.
- History lưu `inv_header_id`, `inv_transaction_id`, `lot_transaction_id` theo đúng chân movement nếu xác định được.

## 5. Quy tắc truy vết history

- `inv_header_id`: chứng từ tồn kho trực tiếp tạo biến động.
- `inv_transaction_id`: dòng giao dịch tồn kho trực tiếp.
- `lot_transaction_id`: dòng biến động lô tương ứng.
- `ref_header_code/ref_id`: tham chiếu nghiệp vụ nguồn; có thể là request, task, PO/SO hoặc loại tham chiếu khác và không thay thế ba cột ID trên.
- Khi chọn `lot_transaction_id`, ưu tiên khớp `inv_transaction_id + lot_id + location_id`. Chỉ fallback theo `lot_id` nếu có đúng một ứng viên.

## 6. Invariant retry và partial issue

- Dispatch vật lý và hoàn tác chạy trong transaction của post/cancel; lỗi sau movement phải rollback toàn bộ.
- Execution `PARTIALLY_ISSUED` vẫn được phép dùng phần lượng còn lại cho GI kế tiếp.
- Availability phải trừ cả execution `PICKED` và `PARTIALLY_ISSUED` chưa xuất hết.
- Redis lock theo request line/header và khóa tồn ngăn hai GI đồng thời dùng cùng phần lượng.
- GI đã `POSTED` không dispatch lại khi API retry.

## 7. Kiểm tra hồi quy

Các thay đổi liên quan phải chạy tối thiểu:

```powershell
.\gradlew.bat :service:test
git diff --check
```
