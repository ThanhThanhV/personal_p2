# Quy ước cấu trúc và đặt tên migration

Tài liệu này là chuẩn bắt buộc khi thêm hoặc sửa chức năng trong
`com.xdp.inv.migrate`. Việc tổ chức package không làm thay đổi URL, JSON contract,
SQL, transaction, lock hoặc công thức nghiệp vụ.

## 1. Cấu trúc package

```text
com.xdp.inv.migrate
├── constant
│   └── MigrationConstants
├── controller
│   ├── GrMigrationController
│   ├── GrPoMigrationController
│   ├── GiMigrationController
│   ├── TransferMigrationController
│   ├── WacMigrationController
│   ├── ExpiryCutoverMigrationController
│   └── InventoryV2MigrationController
├── dto
│   ├── common
│   ├── gr
│   ├── grpo
│   ├── gi
│   ├── transfer
│   ├── wac
│   ├── expiry
│   └── inventory
├── policy
│   └── MigrationKeyPolicy
└── service
    ├── gr
    ├── grpo
    ├── gi
    ├── transfer
    ├── wac
    ├── expiry
    ├── inventory
    └── support
```

Test phải mirror package production tương ứng trong `service/src/test/java`.

## 2. Quy ước tên method

Tên class đã xác định domain nên public method của service chỉ thể hiện hành động:

| Hành động | Ý nghĩa |
|---|---|
| `check` | Dry-run hoặc xác thực dữ liệu nguồn |
| `sync` | Tạo dữ liệu đích còn thiếu từ nguồn |
| `resync` | Đối chiếu và đồng bộ lại dữ liệu đích đã tồn tại |
| `adjust` | Điều chỉnh nghiệp vụ trên chứng từ hiện hữu |
| `rollback` | Hoàn nguyên ảnh hưởng tồn/history của chứng từ |
| `regenerate` | Sinh lại dữ liệu con cho chứng từ nháp |
| `delete` | Xóa vật lý chứng từ được phép xóa |

Không thêm hậu tố chung chung như `Data`, hoặc lặp domain trong tên method:

```java
giMigrationService.adjust(request);
transferMigrationService.rollback(request);
```

Không dùng hậu tố `Data` và không lặp lại tên domain trong method của service.

WAC có nhiều phép tính trong cùng service nên dùng tên mô tả đầy đủ:

```java
calculateGrAverageCost(...)
recalculateHistory(...)
checkDifferences(...)
recalculateGiCost(...)
recalculateAll(...)
```

Helper nội bộ dùng tên thể hiện vai trò, ví dụ `adjustInternalGr` và
`rollbackInternalGr`, đồng thời không công khai ra ngoài package nếu không cần.

## 3. Quy ước DTO

- Mỗi request là một top-level class và đặt trong package domain sở hữu nó.
- Tên theo mẫu `<Domain><Action>Request`, ví dụ `GiRollbackRequest`.
- Dòng chi tiết dùng `<Domain><Action>RowRequest`, ví dụ `GiAdjustRowRequest`.
- Chỉ kế thừa base DTO khi trường có cùng tên và cùng semantics ở mọi domain.
- DTO của domain này không được kế thừa DTO của domain khác. Ví dụ
  `GrPoAdjustRequest` và `GrAdjustRequest` là hai contract độc lập dù JSON hiện tại
  có cấu trúc tương tự nhau.

Các base hiện có:

| Base DTO | Trường dùng chung |
|---|---|
| `MigrationKeyRequest` | `key` |
| `MigrationCodesRequest` | `key`, `codes` |
| `MigrationDocumentRequest` | `key`, `code` |

`check` và `keepDocument` không đặt vào base vì mặc định nghiệp vụ của GR-PO khác
GR, GI và TRANSFER. Việc giữ chúng tại DTO domain tránh thay đổi hành vi builder và
deserialize của payload hiện tại.

### 3.1. Quy tắc kiểu số

- Trường request biểu diễn số lượng, đơn giá, thành tiền, tỷ lệ hoặc giá vốn phải dùng
  `BigDecimal`; không dùng `Double`/`Float`.
- Dữ liệu JDBC số thập phân phải chuyển bằng `BigDecimal` hoặc chuỗi thập phân;
  không đi qua `doubleValue()`/`floatValue()`.
- Không dùng `setScale` hoặc `RoundingMode` trong migration để làm tròn dữ liệu nghiệp vụ.
- Phép chia bắt buộc dùng `MigrationConstants.DECIMAL_CONTEXT`; không cắt số thập phân
  thêm lần nữa trước khi truyền xuống JDBC.

## 4. Quy ước constants

Các giá trị type/state dùng từ hai service trở lên phải khai báo tại
`constant.MigrationConstants`, không lặp chuỗi trong từng service. Các nhóm hiện có:

- `TransactionType`, `TransactionDirection`, `ReferenceType`.
- `Command`, `Allocation`, `AccountingSide`.
- `RollbackMode`, `MigrationMethod`, `ResultState`.
- `PairSide`, `InventoryEntityType`, `Application`, `PricingPipeline`.
- `DECIMAL_CONTEXT` là precision tính toán dùng chung.

Chuỗi trong SQL text block vẫn có thể xuất hiện như literal khi là cú pháp/filter cố định;
Java branching, response mode và tham số ghi DB phải lấy từ `MigrationConstants`.

## 5. Ma trận endpoint và code

URL được giữ nguyên để không ảnh hưởng FE hoặc tích hợp ngoài.

| Nhóm URL | Controller | Service chính |
|---|---|---|
| `/migrate-data/gr-po/**` | `GrPoMigrationController` | `GrMigrationService` facade và các service `grpo` |
| `/migrate-data/gr/**` | `GrMigrationController` | `GrMigrationService` |
| `/migrate-data/gi/**` | `GiMigrationController` | `GiMigrationService` |
| `/migrate-data/transfer/**` | `TransferMigrationController` | `TransferMigrationService` |
| `/migrate-data/wac/**` | `WacMigrationController` hoặc `InventoryV2MigrationController` | service `wac`/`inventory` |
| `/migrate-data/item-expiry/**` | `ExpiryCutoverMigrationController` | service `expiry` (plan thuần RAM, repository theo tập) |

## 6. Quy tắc mở rộng

Khi thêm domain mới:

1. Tạo controller, DTO và service trong package domain riêng.
2. Không đưa DTO mới vào một class container chung.
3. Không thêm method nghiệp vụ mới vào controller/service của domain khác.
4. Tái sử dụng `service.support` chỉ khi thành phần thực sự được ít nhất hai domain dùng.
5. Giữ validator đặc thù ngay trong package service của domain đó.
6. Cập nhật `API.md`, tài liệu domain và test mirror package production.
