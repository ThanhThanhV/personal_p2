# Chuẩn API phê duyệt WMS

> Cập nhật: 2026-07-27  
> Chuẩn tham chiếu: `InvHeaderController`

Tất cả chứng từ WMS dùng cùng một hợp đồng gửi duyệt và callback workflow với
Inventory Core. Chỉ khác base path và loại bản ghi gốc.

## 1. Endpoint chuẩn

| Nghiệp vụ | WMS request | WMS task |
|---|---|---|
| Gửi duyệt | `PUT /wms/request/start-request/{id}` | `PUT /wms/task/start-request/{id}` |
| Hủy yêu cầu duyệt | `PUT /wms/request/cancel-request?status=4` | `PUT /wms/task/cancel-request?status=4` |
| Hoàn thành phê duyệt | `POST /wms/request/finish-request?status={status}` | `POST /wms/task/finish-request?status={status}` |

Header dùng chung:

```http
cid: 100
uid: user.01
Accept-Language: vi
Content-Type: application/json
```

`Accept-Language` được đọc ở API gửi duyệt để tạo `RequestContext` giống
`/inv-header/start-request/{id}`. Hai callback không yêu cầu header này.

## 2. Gửi duyệt

```http
PUT /wms/request/start-request/17001
cid: 100
uid: user.01
Accept-Language: vi
```

Không có request body. `{id}` là ID header WMS request hoặc WMS task tương ứng.
Response dùng envelope chung của `ResponseUtils.handlerSuccess(data)` và chứa
bản ghi sau khi đã chuyển sang `PENDING`.

## 3. Payload callback

`cancel-request` và `finish-request` cùng nhận `WorkflowRequest`:

```json
{
  "requestedBy": "manager.01",
  "rootId": 17001,
  "state": "APPROVED"
}
```

| Field | Bắt buộc | Ý nghĩa |
|---|---:|---|
| `rootId` | Có | ID của WMS request/task đã dùng để khởi tạo workflow |
| `requestedBy` | Theo workflow | Người hoàn thành thao tác phê duyệt |
| `state` | Theo workflow | Nhãn trạng thái từ workflow, phục vụ truy vết |

Giá trị query `status` dùng chung:

| Giá trị | Trạng thái |
|---:|---|
| `1` | APPROVED |
| `3` | REJECTED |
| `4` | CANCELLED |

## 4. Hủy yêu cầu duyệt

```http
PUT /wms/request/cancel-request?status=4
```

```json
{
  "requestedBy": "user.01",
  "rootId": 17001,
  "state": "CANCELLED"
}
```

`status` có thể bỏ trống; backend mặc định là `4` (CANCELLED). Response dùng
`ResponseUtils.handlerSuccess(data)` và trả bản ghi sau khi hủy. Endpoint được
bảo vệ bằng quyền `CANCEL` hoặc `ADMIN`, giống `InvHeaderController`.

## 5. Hoàn thành phê duyệt

Duyệt:

```http
POST /wms/request/finish-request?status=1
```

Từ chối:

```http
POST /wms/request/finish-request?status=3
```

Body dùng payload tại mục 3 và `rootId` phải thuộc đúng company từ header
`cid`. Khi thành công, response là envelope success không có `data`, giống
`/inv-header/finish-request`.

## 6. Quy tắc cấu hình workflow

- Request cấu hình callback với base path `/wms/request`.
- Task cấu hình callback với base path `/wms/task`.
- URL hoàn thành luôn là `/finish-request`; quyết định duyệt/từ chối nằm ở
  query `status`, ID nằm trong `WorkflowRequest.rootId`.
- URL hủy luôn là `/cancel-request`; không đưa ID lên path.
- Không cấu hình workflow vào `/{id}/approve`, `/{id}/reject` hoặc
  `/{id}/close`. Đây là API nghiệp vụ trực tiếp được giữ để tương thích client
  cũ và thao tác quản trị, không phải callback của workflow engine.
- Không gọi callback rồi gọi thêm API trực tiếp cho cùng một quyết định; nếu
  không sẽ xử lý chuyển trạng thái/nghiệp vụ hai lần.

## 7. Ma trận response

| Endpoint | Success response |
|---|---|
| `start-request/{id}` | `handlerSuccess(data)` |
| `cancel-request` | `handlerSuccess(data)` |
| `finish-request` | `handlerSuccess()` |

## Nhật ký callback `finish-request`

Mỗi lần gọi callback kết thúc workflow đều ghi một dòng độc lập vào
`log_sync_data`, kể cả khi transaction nghiệp vụ rollback:

| Endpoint | `type` | `code` | Kết quả |
|---|---|---|---|
| `/wms/request/finish-request` | `WMS_REQUEST` | `WorkflowRequest.rootId` | `SUCCESS` hoặc `ERROR` |
| `/wms/task/finish-request` | `WMS_TASK` | `WorkflowRequest.rootId` | `SUCCESS` hoặc `ERROR` |

`method` lưu tên service và status callback. Khi lỗi, `message_error` và
`stack_trace` giữ nguyên nguyên nhân; việc ghi log chạy bằng transaction
`REQUIRES_NEW` nên không bị mất theo rollback của Request/Task.

Lỗi nghiệp vụ và lỗi validate đều đi qua `ResponseUtils.handlerException(e)`
như nhóm API `InvHeader`.
