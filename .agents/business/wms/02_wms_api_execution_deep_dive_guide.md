# 02. TÀI LIỆU TRUY VẾT CHI TIẾT KỸ THUẬT TỪNG API NGHIỆP VỤ (API EXECUTION DEEP-DIVE GUIDE)

> **Tài liệu Master 2/2**: Chi tiết luồng thực thi của từng API: từ URL Endpoint, Controller Method, Service Method, Sub-Services/Handlers, Repository Methods đến các Bảng Database (Tables/Entities) bị tác động.

---

## I. PHÂN HỆ WMS REQUEST (`/wms/request/**`)

---

### 1. `POST /wms/request/search` - Tìm Kiếm Yêu Cầu Kho
* **API Endpoint**: `POST /wms/request/search`
* **Controller Class**: [WmsRequestController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/controller/WmsRequestController.java#L509)
* **Controller Method**: `public ResponseEntity<?> search(@RequestHeader Long cid, @RequestHeader String uid, @RequestBody WmsRequestSearch search, Pageable pageable)`
* **Service Executed**:
  - `WmsRequestService.search(context, search, pageable)`
  - `WmsRequestService.searchHeadersInternal(context, search, pageable)`
* **Repositories & Methods Called**:
  - `WmsRequestHeaderRepo.search(companyId, search, pageable)` $\rightarrow$ Thực thi JPQL SELECT phân trang trên bảng `wms_request_header`.
* **Bảng Database Tác Động**: `wms_request_header` (SELECT - Read-only).

---

### 2. `POST /wms/request` - Tạo Mới Yêu Cầu Kho (DRAFT)
* **API Endpoint**: `POST /wms/request`
* **Controller Class**: [WmsRequestController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/controller/WmsRequestController.java#L39)
* **Controller Method**: `public ResponseEntity<?> create(@RequestHeader Long cid, @RequestHeader String uid, @RequestBody WmsRequest request)`
* **Service Executed**:
  - `WmsRequestService.createRequest(context, request)`
  - `RedisLockService.execute(lockKey, ...)` $\rightarrow$ Tạo Distributed Lock theo `companyId` + `code`.
  - `WmsRequestService.createRequestLocked(context, request)`
  - `WmsRequestProcessSaveHandler.validate()` & `preProcess()` (Strategy theo loại Request: Inbound/Outbound/Transfer).
  - `WmsEnrichmentService.enrichRequestHeader(context, header, headerDTO)`
  - `WmsConfigService.snapshot(context, ...)`
* **Repositories & Methods Called**:
  - `WmsRequestHeaderRepo.findByCompanyIdAndCode(companyId, code)` $\rightarrow$ Kiểm tra trùng mã Yêu cầu.
  - `WmsRequestHeaderRepo.save(headerEntity)` $\rightarrow$ Lưu thông tin Header (Trạng thái `5` - DRAFT).
  - `WmsRequestLineRepo.saveAll(lineEntities)` $\rightarrow$ Lưu thông tin Line kèm bộ 3 tham chiếu (`refType`, `refHeaderCode`, `refId`).
* **Bảng Database Tác Động**: `wms_request_header` (INSERT), `wms_request_line` (INSERT).

---

### 3. `PUT /wms/request/{id}` - Cập Nhật Yêu Cầu Kho
* **API Endpoint**: `PUT /wms/request/{id}`
* **Controller Class**: [WmsRequestController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/controller/WmsRequestController.java#L56)
* **Controller Method**: `public ResponseEntity<?> update(@RequestHeader Long cid, @RequestHeader String uid, @PathVariable Long id, @RequestBody WmsRequest request)`
* **Service Executed**:
  - `WmsRequestService.updateRequest(context, id, request)`
  - `WmsRequestService.updateRequestLocked(context, id, request)`
* **Repositories & Methods Called**:
  - `WmsRequestHeaderRepo.findByIdAndCompanyId(id, companyId)` $\rightarrow$ Lấy bản ghi cũ (Validate `status == 5`).
  - `WmsRequestLineRepo.deleteByHeaderId(id)` $\rightarrow$ Xóa toàn bộ danh sách dòng chi tiết cũ.
  - `WmsRequestHeaderRepo.save(updatedHeader)` $\rightarrow$ Cập nhật thông tin Header mới.
  - `WmsRequestLineRepo.saveAll(newLines)` $\rightarrow$ Ghi danh sách dòng chi tiết mới.
* **Bảng Database Tác Động**: `wms_request_header` (UPDATE), `wms_request_line` (DELETE & INSERT).

---

### 4. `DELETE /wms/request/{id}` - Xóa Nháp Yêu Cầu Kho
* **API Endpoint**: `DELETE /wms/request/{id}`
* **Controller Class**: [WmsRequestController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/request/controller/WmsRequestController.java#L92)
* **Controller Method**: `public ResponseEntity<?> delete(@RequestHeader Long cid, @RequestHeader String uid, @PathVariable Long id)`
* **Service Executed**: `WmsRequestService.deleteRequest(context, id)`
* **Repositories & Methods Called**:
  - `WmsRequestHeaderRepo.findByIdAndCompanyId(id, companyId)` $\rightarrow$ Kiểm tra trạng thái DRAFT (`status = 5`).
  - `WmsRequestLineRepo.deleteByHeaderId(id)` $\rightarrow$ Xóa các dòng chi tiết.
  - `WmsRequestHeaderRepo.delete(header)` $\rightarrow$ Xóa bản ghi Header.
* **Bảng Database Tác Động**: `wms_request_line` (DELETE), `wms_request_header` (DELETE).

---

### 5. NHÓM SEARCH REF (`.../available-{...}/**`) - REQUEST LAYER

#### 5.1. `POST /wms/request/available-inbound/search` & `GET /wms/request/available-inbound/{id}/lines`
* **Controller Methods**: `searchAvailableInbound()`, `getAvailableInboundLines()`
* **Services Executed**: `WmsRequestService.searchAvailableInboundRequests()`, `getAvailableInboundLines()`
* **Repositories Called**:
  - `WmsRequestHeaderRepo.searchAvailableInbound(companyId, search, pageable)`
  - `WmsRequestLineRepo.findAvailableInboundLines(headerId)`
* **Mục đích**: Tra cứu danh sách `REQ-GR` hoặc Đơn mua hàng `PO` còn lượng chưa nhập để hiển thị trên màn hình Lập Phiếu Nhập Kho.

#### 5.2. `POST /wms/request/available-picking/search` & `GET /wms/request/available-picking/{id}/lines`
* **Controller Methods**: `searchAvailablePicking()`, `getAvailablePickingLines()`
* **Services Executed**: `WmsRequestService.searchAvailablePickingRequests()`, `getAvailablePickingLines()`
* **Repositories Called**:
  - `WmsRequestHeaderRepo.searchAvailablePicking(companyId, search, pageable)`
  - `WmsRequestLineRepo.findAvailablePickingLines(headerId)`
* **Mục đích**: Tra cứu các `REQ-GI` đã duyệt chưa tạo đủ task picking.

#### 5.3. `POST /wms/request/available-outbound/search` & `GET /wms/request/available-outbound/{id}/lines`
* **Controller Methods**: `searchAvailableOutbound()`, `getAvailableOutboundLines()`
* **Services Executed**: `WmsRequestService.searchAvailableOutboundRequests()`, `getAvailableOutboundLines()`
* **Repositories Called**: `WmsRequestHeaderRepo.searchAvailableOutbound()`, `WmsRequestLineRepo.findAvailableOutboundLines()`

#### 5.4. `POST /wms/request/available-transfer/search` & `GET /wms/request/available-transfer/{id}/lines`
* **Controller Methods**: `searchAvailableTransfer()`, `getAvailableTransferLines()`
* **Services Executed**: `WmsRequestService.searchAvailableTransferRequests()`, `getAvailableTransferLines()`
* **Repositories Called**: `WmsRequestHeaderRepo.searchAvailableTransfer()`, `WmsRequestLineRepo.findAvailableTransferLines()`

---

### 6. WORKFLOW REQUEST: `start-request`, `cancel-request`, `finish-request`

#### 6.1. `PUT /wms/request/start-request/{id}` - Gửi Duyệt Yêu Cầu
* **Controller Method**: `WmsRequestController.startRequest(cid, uid, locale, id)`
* **Service Executed**: `WmsRequestWorkflowService.startRequest(context, id)`
* **Repositories Called**:
  - `WmsRequestHeaderRepo.findById(id)` $\rightarrow$ Check `status == 5` (DRAFT).
  - `WmsRequestHeaderRepo.save(header)` $\rightarrow$ Chuyển `status = 2` (PENDING_APPROVAL).
* **Bảng Database Tác Động**: `wms_request_header` (UPDATE status = 2).

#### 6.2. `PUT /wms/request/cancel-request` - Hủy Yêu Cầu
* **Controller Method**: `WmsRequestController.cancelRequest(cid, uid, status, request)`
* **Service Executed**: `WmsRequestWorkflowService.cancelRequest(context, status, request)`
* **Repositories Called**:
  - `WmsRequestHeaderRepo.findById(id)`
  - `ItemWarehouseAllocationRepo.deleteByRefHeaderCode(...)` $\rightarrow$ Rollback lại lượng hàng đã giữ (nếu là `REQ-GI`).
  - `WmsRequestHeaderRepo.save(header)` $\rightarrow$ Chuyển `status = 4` (CANCELLED).
* **Bảng Database Tác Động**: `wms_request_header` (UPDATE status = 4), `item_warehouse_allocation` (DELETE/UPDATE).

#### 6.3. `POST /wms/request/finish-request` - Phê Duyệt / Hoàn Tất Yêu Cầu
* **Controller Method**: `WmsRequestController.finishRequest(cid, uid, status, request)`
* **Service Executed**: `WmsRequestWorkflowService.finishRequest(context, status, request)`
* **Sub-Services & Repositories Called**:
  - `WmsOutboundAllocationService.allocateRequest(context, header, lines)` [Nếu là `REQ-GI`]
  - `ItemWarehouseAllocationRepo.saveAll(allocations)` $\rightarrow$ Tăng lượng giữ hàng `allocated_gi`.
  - `WmsRequestHeaderRepo.save(header)` $\rightarrow$ Chuyển `status = 1` (APPROVED).
* **Bảng Database Tác Động**: `wms_request_header` (UPDATE status = 1), `item_warehouse_allocation` (INSERT/UPDATE).

---

## II. PHÂN HỆ WMS TASK (`/wms/task/**`)

---

### 1. `POST /wms/task/search` - Tìm Kiếm Tác Vụ Vận Hành Kho
* **API Endpoint**: `POST /wms/task/search`
* **Controller Class**: [WmsTaskController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/operation/controller/WmsTaskController.java#L295)
* **Controller Method**: `public ResponseEntity<?> searchTasks(@RequestHeader Long cid, @RequestHeader String uid, @RequestBody WmsTaskSearch search, Pageable pageable)`
* **Service Executed**: `WmsTaskService.searchTasks(context, search, pageable)`
* **Repositories Called**: `WmsTaskRepo.search(companyId, search, pageable)`
* **Bảng Database Tác Động**: `wms_task` (SELECT - Read-only).

---

### 2. `POST /wms/task` - Tạo Mới Tác Vụ WMS (DRAFT)
* **API Endpoint**: `POST /wms/task`
* **Controller Class**: [WmsTaskController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/operation/controller/WmsTaskController.java#L35)
* **Controller Method**: `public ResponseEntity<?> create(@RequestHeader Long cid, @RequestHeader String uid, @RequestBody WmsTaskRequest payload)`
* **Service Executed**: `WmsTaskService.createTask(context, payload)`
* **Repositories Called**:
  - `WmsTaskRepo.findByCompanyIdAndCode(companyId, code)` $\rightarrow$ Check trùng mã task.
  - `WmsTaskRepo.save(taskEntity)` $\rightarrow$ Ghi Task Header (`status = 5`).
  - `WmsTaskLineRepo.saveAll(lineEntities)` $\rightarrow$ Ghi các dòng vị trí cất/lấy hàng.
* **Bảng Database Tác Động**: `wms_task` (INSERT), `wms_task_line` (INSERT).

---

### 3. `PUT /wms/task/{id}` - Cập Nhật Tác Vụ WMS
* **API Endpoint**: `PUT /wms/task/{id}`
* **Controller Class**: [WmsTaskController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/operation/controller/WmsTaskController.java#L55)
* **Controller Method**: `public ResponseEntity<?> update(@RequestHeader Long cid, @RequestHeader String uid, @PathVariable Long id, @RequestBody WmsTaskRequest payload)`
* **Service Executed**: `WmsTaskService.updateTask(context, id, payload)`
* **Repositories Called**:
  - `WmsTaskRepo.findById(id)` $\rightarrow$ Check `status == 5` (DRAFT).
  - `WmsTaskLineRepo.deleteByTaskId(id)` $\rightarrow$ Xóa dòng cũ.
  - `WmsTaskRepo.save(updatedTask)` $\rightarrow$ Lưu Header.
  - `WmsTaskLineRepo.saveAll(newLines)` $\rightarrow$ Lưu dòng mới.
* **Bảng Database Tác Động**: `wms_task` (UPDATE), `wms_task_line` (DELETE & INSERT).

---

### 4. `DELETE /wms/task/{id}` - Xóa Nháp Tác Vụ WMS
* **API Endpoint**: `DELETE /wms/task/{id}`
* **Controller Class**: [WmsTaskController](file:///D:/SOURCE_CODE/sicix-v3/erp/scm/scm-inv-service/service/src/main/java/com/xdp/inv/wms/operation/controller/WmsTaskController.java#L73)
* **Controller Method**: `public ResponseEntity<?> delete(@RequestHeader Long cid, @RequestHeader String uid, @PathVariable Long id)`
* **Service Executed**: `WmsTaskService.deleteTask(context, id)`
* **Repositories Called**:
  - `WmsTaskRepo.findById(id)` $\rightarrow$ Check `status == 5`.
  - `WmsTaskLineRepo.deleteByTaskId(id)` $\rightarrow$ Xóa chi tiết dòng task.
  - `WmsTaskRepo.delete(task)` $\rightarrow$ Xóa Header task.
* **Bảng Database Tác Động**: `wms_task_line` (DELETE), `wms_task` (DELETE).

---

### 5. API TỰ ĐỘNG SINH TASK VẬN HÀNH

#### 5.1. `POST /wms/task/generate-putaway/{grCode}` - Sinh Task Cất Hàng Từ GR
* **Controller Method**: `WmsTaskController.generatePutAway(cid, uid, grCode)`
* **Service Executed**: `WmsTaskService.generatePutAwayTask(context, grCode)`
* **Repositories Called**:
  - `InvHeaderRepo.findByCode(grCode)` $\rightarrow$ Lấy phiếu nhập kho đã duyệt.
  - `WmsTaskRepo.save()` & `WmsTaskLineRepo.saveAll()` $\rightarrow$ Tạo task `TSK-PUT`.
* **Bảng Database Tác Động**: `wms_task` (INSERT), `wms_task_line` (INSERT).

#### 5.2. `POST /wms/task/generate-picking/request/{requestCode}` - Sinh Task Picking Từ REQ-GI
* **Controller Method**: `WmsTaskController.generatePickingFromRequest(cid, uid, requestCode, payload)`
* **Service Executed**: `WmsTaskService.generatePickingTaskFromRequest(context, requestCode, payload)`
* **Sub-Services & Repositories Called**:
  - `WmsPickingPlanService.calculatePickingLocations()` $\rightarrow$ Thuật toán gợi ý vị trí FIFO/FEFO.
  - `ItemLocationRepo.findAvailableLocations()`
  - `WmsTaskRepo.save()` & `WmsTaskLineRepo.saveAll()` $\rightarrow$ Tạo task `TSK-PICK`.
* **Bảng Database Tác Động**: `wms_task` (INSERT), `wms_task_line` (INSERT).

#### 5.3. `POST /wms/task/{id}/execute` - Thực Thi Tác Vụ WMS Từ Mobile PDA
* **Controller Method**: `WmsTaskController.executeTask(cid, uid, id, executions)`
* **Service Executed**: `WmsTaskService.executeTask(context, id, executions)`
* **Strategy Handlers & Repositories Called**:
  - [Nếu `taskType = PUT_AWAY`]: `PutAwayTaskProcessSaveHandler.handle()`
    - `ItemLocationService.increaseLocationStock()` $\rightarrow$ `ItemLocationRepo.save()` (UPDATE/INSERT `item_location`)
    - `ItemLocationHistoryRepo.save()` (INSERT `item_location_history` command = `INCREASE`)
  - [Nếu `taskType = PICKING`]: `PickingTaskProcessSaveHandler.handle()`
    - `ItemLocationService.decreaseLocationStock()` $\rightarrow$ `ItemLocationRepo.save()` (UPDATE `item_location`)
    - `ItemLocationHistoryRepo.save()` (INSERT `item_location_history` command = `DECREASE`)
  - `WmsTaskLineRepo.saveAll(updatedTaskLines)` $\rightarrow$ Cập nhật `executedQuantity`.
  - `WmsTaskRepo.save(task)` $\rightarrow$ Cập nhật trạng thái Task = `COMPLETED` (`4`).
* **Bảng Database Tác Động**: `item_location` (UPDATE/INSERT), `item_location_history` (INSERT), `wms_task_line` (UPDATE), `wms_task` (UPDATE).

---

### 6. NHÓM SEARCH REF (`.../available-{...}/**`) - TASK LAYER

#### 6.1. `POST /wms/task/available-put-away/search` & `GET /wms/task/available-put-away/{headerId}/lines`
* **Controller Methods**: `searchAvailablePutAway()`, `getAvailablePutAwayLines()`
* **Services Executed**: `WmsTaskService.searchAvailablePutAwayTasks()`, `getAvailablePutAwayTaskLines()`
* **Repositories Called**:
  - `WmsTaskRepo.searchAvailablePutAway(companyId, search, pageable)`
  - `WmsTaskLineRepo.findAvailablePutAwayLines(headerId)`
* **Mục đích**: Tra cứu các phiếu nhập kho hoặc task cất hàng chưa hoàn tất vị trí.

---

### 7. WORKFLOW TASK: `start-request`, `cancel-request`, `finish-request`

#### 7.1. `PUT /wms/task/start-request/{id}` - Gửi Duyệt Task
* **Controller Method**: `WmsTaskController.startRequest(cid, uid, locale, id)`
* **Service Executed**: `WmsTaskService.startRequest(context, id)`
* **Repositories Called**: `WmsTaskRepo.save(task)` $\rightarrow$ UPDATE `status = 2` (PENDING).

#### 7.2. `PUT /wms/task/cancel-request` - Hủy Task
* **Controller Method**: `WmsTaskController.cancelRequest(cid, uid, status, request)`
* **Service Executed**: `WmsTaskService.cancelRequest(context, status, request)`
* **Repositories Called**: `WmsTaskRepo.save(task)` $\rightarrow$ UPDATE `status = 4` (CANCELLED).

#### 7.3. `POST /wms/task/finish-request` - Phê Duyệt / Hoàn Tất Task
* **Controller Method**: `WmsTaskController.finishRequest(cid, uid, status, request)`
* **Service Executed**: `WmsTaskService.finishRequest(context, status, request)`
* **Repositories Called**: `WmsTaskRepo.save(task)` $\rightarrow$ UPDATE `status = 1` (APPROVED/COMPLETED).

---

## III. PHÂN HỆ CHỨNG TỪ KHO LÕI INVENTORY (`/inv-header/**`)

---

### 1. `POST /inv-header/create` - Tạo Phiếu Kho Lõi Direct/WMS
* **Controller Method**: `InvHeaderController.createV2(cid, uid, request)`
* **Service Executed**: `InvHeaderService.createV2(context, request)`
* **Repositories Called**:
  - `InvHeaderRepo.save(header)` $\rightarrow$ INSERT `inv_header` (status = `2` - PENDING).
  - `InvTransactionCustomRepository.batchSave(transactions)` $\rightarrow$ JDBC Batch INSERT `inv_transaction`.
  - `LotTransactionCustomRepository.batchSave(lotTransactions)` $\rightarrow$ JDBC Batch INSERT `lot_transaction`.
* **Bảng Database Tác Động**: `inv_header` (INSERT), `inv_transaction` (INSERT), `lot_transaction` (INSERT).

---

### 2. `POST /inv-header/finish-request?status=1` - Duyệt Phiếu Kho Lõi & Chạy Handlers Hạch Toán Tồn Kho + Giá Vốn
* **Controller Method**: `InvHeaderController.finishRequest(cid, uid, status = 1, workflowRequest)`
* **Service Executed**:
  - `InvHeaderService.finishRequest(context, status, workflowRequest)`
  - `InvHeaderService.finishRequestInTransaction(context, status, headerId)`
  - `InvHeaderService.processSync(context, headerDTO, prevStatus)`
* **Router Calculation Handlers Executed**:
  - [Nhập kho `GR-*`]: `GRCalculationHandler.calculate()`
    - `LotMasterRepo.save()` & `LotHistoryRepo.save()` (command = `INCREASE`)
    - `ItemWarehouseRepo.updateOnHandAndAvailable()` $\rightarrow$ UPDATE `item_warehouse`
    - `ItemSiteRepo.recalculateMovingAverageCost()` $\rightarrow$ UPDATE `item_site` (Đơn giá trung bình di động)
  - [Xuất kho `GI-*`]: `GICalculationHandler.calculate()`
    - `ItemWarehouseAllocationRepo.releaseAllocation()` $\rightarrow$ UPDATE/DELETE `item_warehouse_allocation`
    - `LotMasterRepo.decreaseAvailable()` & `LotHistoryRepo.save()` (command = `DECREASE`)
    - `ItemWarehouseRepo.decreaseOnHandAndAvailable()` $\rightarrow$ UPDATE `item_warehouse`
    - `InvTransactionRepo.updateUnitCost()` $\rightarrow$ Gán giá xuất kho từ `item_site`
  - [Điều chuyển `TRN`]: `TransferCalculationHandler.calculate()`
    - `TransferLotCalculationProcessor.process()` $\rightarrow$ Trừ Lô & Tồn nguồn, Tăng Lô & Tồn đích.
    - `ItemSiteService.processItemSiteWithCostRecalculation()` $\rightarrow$ Tính lại giá vốn nếu khác Site.
    - `InvAccountingRepo.saveAll()` $\rightarrow$ INSERT `inv_accounting` cặp bút toán DEBIT/CREDIT.
* **Repositories Called**: `InvHeaderRepo.save(header)` $\rightarrow$ UPDATE `inv_header` (status = `1` - APPROVED).
* **Bảng Database Tác Động**: `inv_header`, `item_warehouse`, `item_site`, `lot_master`, `lot_history`, `item_warehouse_history`, `item_site_history`, `item_warehouse_allocation`, `inv_accounting`.

---

### 3. `POST /inv-header/import-data` - Import Dữ Liệu Điều Chuyển Kho Hàng Loạt
* **Controller Method**: `InvHeaderController.importData(cid, uid, importRequest)`
* **Service Executed**: `InvHeaderService.importData()` $\rightarrow$ `TransferImportHandler.process()`
* **Repositories Called**:
  - `LotMasterRepo.findByLotCode()` $\rightarrow$ Resolve `itemCode`, `warehouseCode`, `locationCode`.
  - `WarehouseLocationRepo.findByCode()` $\rightarrow$ Validate `toLocationCode`.
  - `InvHeaderRepo.save()` $\rightarrow$ INSERT `inv_header` (transType = `TRN`).
  - `InvTransactionCustomRepository.batchSave()` $\rightarrow$ Batch INSERT dòng `SOURCE` và `TARGET`.
* **Bảng Database Tác Động**: `inv_header` (INSERT), `inv_transaction` (INSERT).
