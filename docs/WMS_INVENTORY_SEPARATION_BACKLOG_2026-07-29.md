# Decision log: tách tồn kho gốc và tồn vị trí WMS

Ngày chốt: 29/07/2026.

> Đây là tài liệu định hướng và backlog migration, không phải xác nhận toàn bộ code hiện tại đã đáp ứng. Những mục đánh dấu **Cần sửa** phải được rà soát trước khi thay đổi calculation hoặc đưa WMS vào vận hành chính thức.

## 1. Vấn đề hiện tại

Luồng kho cũ cho phép đưa `location_id` vào khóa tồn của `item_warehouse` và ghi lịch sử tương ứng vào `item_warehouse_history`. Khi bật WMS, cách này làm một khái niệm vị trí được ghi đồng thời vào hai hệ tồn:

- `item_warehouse` vừa đại diện tồn cấp kho, vừa đại diện tồn cấp vị trí;
- `item_location` cũng đại diện tồn vật lý tại vị trí;
- GR, GI, Adjustment và Transfer có nguy cơ cộng/trừ hai lần hoặc kiểm tra nhầm nguồn tồn;
- tổng tồn cấp kho có thể bị trộn với tổng các vị trí vật lý;
- luồng xuất sau Picking có thể quay lại tìm tồn tự do trong `item_warehouse`, mặc dù nguồn hợp lệ phải là lượng đã Picking.

## 2. Quyết định về quyền sở hữu dữ liệu

### 2.1. Tồn kho chính thức

`item_warehouse` và `item_warehouse_history` chỉ quản lý tồn chính thức ở cấp:

```text
company + item + site + warehouse
```

- Không dùng vị trí vật lý WMS để tạo một bucket `item_warehouse` mới.
- Với luồng WMS đích, `location_id` của bucket tồn chính thức phải là `NULL`.
- Các bảng này vẫn là nguồn cho tổng tồn cấp kho, reservation/allocation và ghi sổ kho.

### 2.2. Tồn vật lý WMS

`item_location` và `item_location_history` quản lý tồn vật lý ở cấp:

```text
company + item + site + warehouse + location + lot
```

- Chỉ thay đổi khi hàng được đưa vào vị trí, di chuyển giữa các vị trí hoặc rời vị trí.
- Put-away, Picking, dispatch, put-back và location transfer phải thao tác trên hệ này.
- Mọi thay đổi phải có history tương ứng và đủ khóa truy vết chứng từ/task.

### 2.3. Allocation

`item_warehouse_allocation` giữ reservation logic của tồn chính thức. Allocation không phải tồn vật lý và không tự làm thay đổi `item_location`.

REQ-GI giữ tồn cấp kho trước. Picking sau đó phân bổ lượng đã giữ xuống vị trí vật lý và lưu liên kết:

- `requestHeaderId`;
- `requestLineId`;
- `requestAllocationId`;
- `inventoryStockId` và `inventoryLocationId` của bucket chính thức;
- `sourceLocationId`, `targetLocationId`, `lotId` của movement vật lý.

## 3. Ma trận nghiệp vụ đích

| Nghiệp vụ | `item_warehouse` / history | `item_location` / history | Ghi chú |
|---|---|---|---|
| GR chỉ nhập đến kho | Tăng như luồng kho gốc | Sinh ngầm tồn vật lý ban đầu đầy đủ khi WMS yêu cầu | Không tạo bucket `item_warehouse` theo vị trí |
| GR nhập trực tiếp đến vị trí WMS | Không tăng/giảm bucket vị trí trong `item_warehouse` | Tăng đúng location + lot | Tồn cấp kho phải được ghi đúng một lần theo quy tắc chứng từ, không cộng thêm vì location |
| Put-away | Không đổi tồn chính thức | Giảm nguồn, tăng đích; ghi hai history | Movement nội bộ không đổi tổng tồn kho |
| Picking `MOVE_TO_STAGING` | Không đổi tồn chính thức | Giảm nguồn, tăng staging | Ghi execution theo vị trí/lô |
| Picking `CONFIRM_ONLY` | Không đổi tồn chính thức | Chưa movement | Chỉ xác nhận nguồn vật lý sẽ được dispatch |
| GI trực tiếp, không qua Picking | Giảm/giữ theo luồng kho gốc | Nếu WMS quản lý vật lý thì phải giảm vị trí nguồn tương ứng | Nguồn được chọn trực tiếp từ tồn khả dụng |
| GI từ REQ-GI + Picking | Không tìm lại tồn tự do; dùng allocation đã giữ và ghi giảm sổ kho khi post | Chọn/check theo Picking execution; dispatch giảm staging/nguồn | Không dùng `fromLocationId` làm bucket `item_warehouse` |
| Adjustment cấp kho | Điều chỉnh tồn chính thức | Đồng bộ movement vật lý theo chính sách WMS | Phải xác định rõ location đích/nguồn nếu WMS bật |
| Adjustment tại vị trí | Không tạo/cập nhật bucket `item_warehouse` theo vị trí | Điều chỉnh location + lot và history | Nếu làm thay đổi tổng kho thì phải có bút toán cấp kho riêng, không tái dùng location bucket |
| Transfer giữa kho | Giảm kho nguồn, tăng kho đích | Giảm location nguồn, tăng location đích | Hai hệ cập nhật trong cùng transaction nhưng không dùng chung khóa/bản ghi |
| Transfer nội bộ cùng kho | Không đổi tổng tồn chính thức | Giảm location nguồn, tăng location đích | Không ghi movement giả vào `item_warehouse` |

## 4. Outbound sau Picking

### 4.1. Nguồn danh sách tham chiếu

Màn hình xuất kho thực tế phải đứng từ Picking task, không đứng trực tiếp từ dòng REQ-GI:

```text
GI thực tế
  -> Picking task
    -> Picking execution theo location + lot
      -> REQ-GI line + request allocation
```

`available-outbound/search` phải trả Picking task còn execution khả dụng. `available-outbound/{id}/lines` nhận Picking task ID và trả từng execution còn lượng:

```text
available = picking_execution.quantity
          - SUM(active picking_issue_link.quantity)
```

Mỗi dòng trả về phải giữ đồng thời:

- `pickingTaskId`, `pickingTaskLineId`, `pickingExecutionId`;
- `fromLocationId`: vị trí vật lý đã lấy;
- `targetLocationId`: staging nếu có;
- `lotId` và `locationLotCode`;
- `requestHeaderId`, `requestLineId`, `requestAllocationId`;
- `inventoryStockId`, `inventoryLocationId`: chỉ dùng để truy vết bucket chính thức, không thay thế vị trí vật lý.

### 4.2. Lưu và gửi duyệt GI

Đối với GI từ Picking:

- Không chạy lại thuật toán tìm tồn tự do theo `warehouse + location` như GI cũ.
- Không lấy `fromLocationId` để tìm `item_warehouse`.
- Kiểm tra nguồn bằng Picking execution, `item_location`, lot vật lý và phần quantity chưa có issue-link.
- Tạo `WmsPickingIssueLink` để claim đúng execution; retry không được claim hai lần.
- Allocation REQ-GI đã được giữ từ trước, nên bước này chỉ liên kết/consume allocation tương ứng, không chọn lại allocation khác.

### 4.3. Phê duyệt/posting GI

Hai tác động khác nhau phải xảy ra đúng một lần:

1. Ghi sổ kho chính thức: consume allocation và giảm tổng tồn cấp kho trong `item_warehouse`/lot/item-site.
2. Dispatch vật lý: giảm `item_location` tại staging hoặc nguồn của execution và ghi `item_location_history`.

Không được:

- giảm `item_warehouse` theo `fromLocationId`;
- query lại tồn tự do rồi giữ lần hai;
- giảm `item_location` cả lúc claim và lúc post;
- cộng `issuedQuantity` ở nhiều service.

## 5. Các điểm code cần rà soát

### 5.1. Calculation tồn chính thức

| Khu vực | Hiện trạng cần kiểm tra | Hướng sửa |
|---|---|---|
| `handler/sync_calculation/common/CalculationBusiness.java` | `processItemWarehouse` đang hỗ trợ key có location | Tách key cấp kho khỏi key location; không tạo bucket vị trí khi WMS bật |
| `handler/sync_calculation/gr/GRCalculationHandler.java` | GR ghi `ItemWarehouse` và history | Sau ghi kho, sinh/đồng bộ `ItemLocation` theo chính sách; tránh ghi location vào `ItemWarehouse` |
| `handler/sync_calculation/gi/GICalculationHandler.java` | GI lookup và giảm `ItemWarehouse`/lot | Switch theo execution mode; GI từ Picking không lookup tồn tự do bằng vị trí vật lý |
| `handler/sync_calculation/adjust/AdjustCalculationHandler.java` | Adjustment dùng `processItemWarehouse` | Phân nhánh adjustment cấp kho và adjustment vị trí |
| `handler/sync_calculation/transfer/TransferCalculationHandler.java` | Transfer cập nhật `ItemWarehouse` hai đầu | Phân biệt transfer giữa kho và movement nội bộ cùng kho; bổ sung/đối soát `ItemLocation` |

### 5.2. Tồn vật lý

| Khu vực | Trách nhiệm đích |
|---|---|
| `handler/sync_calculation/common/ItemLocationCalculationProcessor.java` | Điểm chung cập nhật `item_location` và history; bảo đảm idempotency và không chạm `item_warehouse` |
| `wms/operation/handler/process_save/PutAwayTaskProcessSaveHandler.java` | Put-away chỉ movement vật lý |
| `wms/operation/service/PickingLocationMovementService.java` | Move-to-staging, dispatch và put-back trên `item_location` |
| `wms/operation/model/WmsPickingExecution.java` | Snapshot chính xác source/target location, lot và bucket tồn chính thức |

### 5.3. Allocation và outbound

| Khu vực | Việc cần bảo đảm |
|---|---|
| `service/ItemWarehouseAllocationService.java#normalizeRequestGiStorageEntities` | Không gán vị trí vật lý Picking vào `InvTransaction.locationId` của bucket chính thức |
| `service/ItemWarehouseAllocationService.java#claimRequestGI` | Khi `requirePicking=true`, chỉ claim từ execution khả dụng và allocation đã liên kết |
| `wms/request/service/WmsRequestService.java#searchAvailableOutboundRequests` | Search theo Picking task, không theo tồn `item_warehouse` |
| `wms/request/service/WmsRequestService.java#getAvailableOutboundLines` | Trả execution theo location + lot, không trả dòng REQ-GI tổng hợp |
| `wms/operation/repository/WmsTaskRepo.java#searchAvailableOutboundPickingTasks` | Chỉ trả task có execution `PICKED/PARTIALLY_ISSUED` còn quantity |
| `service/InvHeaderService.java#startRequestInTransaction` | Không giữ tồn lần hai; claim phải dùng issue-link/allocation nguồn |
| `service/InvHeaderService.java#processSync` | Posting cập nhật sổ kho và dispatch vật lý đúng một lần trong cùng transaction |

### 5.4. Query/list tồn

Mọi API danh sách tồn phải khai báo rõ mục đích:

- Danh sách tồn cấp kho, reservation, báo cáo kế toán: đọc `item_warehouse`.
- Danh sách vị trí để Put-away/Picking/scan: đọc `item_location`.
- Danh sách xuất sau Picking: đọc Picking execution kết hợp `item_location` và issue-link.
- Không fallback âm thầm từ `item_location` sang `item_warehouse`; nếu thiếu dữ liệu vật lý phải báo lỗi migration/reconciliation.

## 6. Kế hoạch migration dữ liệu

1. Tìm mọi `item_warehouse.location_id IS NOT NULL` và đối soát với `item_location`.
2. Xác định bucket vị trí nào đang bị cộng trùng vào tồn cấp kho.
3. Backfill `item_location`/history từ chứng từ và lịch sử movement có thể truy vết.
4. Hợp nhất tồn chính thức về bucket `location_id IS NULL` theo item + site + warehouse.
5. Đối chiếu bất biến:

```text
tổng item_location theo item + site + warehouse
= tồn vật lý có thể giải trình

item_warehouse cấp kho
= tồn chính thức sau reservation/posting
```

Hai số có thể lệch tạm thời vì staging, hàng đang xử lý hoặc reconciliation, nhưng mọi chênh lệch phải giải thích được bằng execution/allocation đang mở.

6. Chỉ sau khi migration và reconciliation đạt yêu cầu mới chặn code tạo `item_warehouse` có location.

## 7. Kiểm thử bắt buộc khi triển khai

- GR 100 ở cấp kho, tự sinh đủ tồn vật lý.
- Put-away 100 vào A/B/C; tổng vị trí bằng 100 và tổng kho không tăng thêm.
- REQ-GI giữ 100 ở cấp kho, không giảm vị trí.
- Picking từ A/B/C tạo ba execution và movement đúng.
- `available-outbound` trả Picking task và ba dòng vị trí/lô.
- Hai GI partial không dùng trùng một execution.
- Hủy GI draft trả lại issue-link nhưng không hoàn Picking đã có.
- Post GI giảm tổng kho đúng một lần và giảm staging/nguồn vật lý đúng một lần.
- Transfer nội bộ không đổi tổng kho; transfer khác kho đổi đúng hai bucket kho và hai đầu vị trí.
- Adjustment vị trí không sinh bucket `item_warehouse` có location.
- Retry post/cancel không tạo history hoặc movement trùng.

## 8. Trạng thái triển khai tại thời điểm ghi log

- Đã có `item_location`, `item_location_history`, Picking execution và issue-link.
- `available-outbound` đang được chuyển sang nguồn Picking task/execution.
- Calculation cũ vẫn còn nhiều nhánh xử lý `item_warehouse` theo location.
- Chưa được coi là hoàn thành việc tách hai hệ tồn cho đến khi các mục phần 5–7 được triển khai và kiểm thử.
