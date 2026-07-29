# Quy hoạch bộ test WMS

> Cập nhật: 2026-07-29. Cây test phải phản chiếu 1:1 package production dưới
> `service/src/main/java/com/xdp/inv/wms`; không đặt test nghiệp vụ mới trong
> package facade chung nếu class production đã được tách theo `command`,
> `workflow`, `query`, `execution`, `inbound`, `outbound` hoặc `transfer`.

## 1. Quy ước chung

- Unit test: `*Test`, Mockito/JUnit, không khởi Spring context.
- Repository/JPA test: `*JpaTest`, H2 hoặc PostgreSQL Testcontainers khi cần
  kiểm tra SQL/PostgreSQL-specific.
- Luồng transaction/Redis: `*IntegrationTest`, PostgreSQL + Redis thật;
  không giả lập lock khi kiểm thử cạnh tranh.
- Mỗi test command/execution có tối thiểu happy path, validation/rollback,
  retry idempotency và concurrent-overclaim/overexecute nếu class chạm số lượng.
- Test fixture dùng `Wms*TestData` đặt cùng package test hoặc `support/`;
  không tạo fixture dùng chung làm che khuất item/site/warehouse/location/lot.

## 2. Cây thư mục đích

```text
service/src/test/java/com/xdp/inv/wms/
├── service/
│   ├── WmsConfigServiceTest.java
│   ├── WmsEnrichmentServiceTest.java
│   └── WmsGiExecutionPolicyServiceTest.java
├── request/
│   ├── dto/                         # mapping DTO, ID/code và location options
│   ├── model/                       # state/config snapshot/fulfillment invariant
│   ├── repository/                  # JpaTest và custom SQL của request
│   ├── handler/
│   │   ├── process_save/             # save REQ-GR/REQ-GI/REQ-TRN
│   │   └── workflow/                 # handler theo loại request + fallback
│   └── service/
│       ├── command/                  # create/update/delete draft, lock
│       ├── workflow/                 # start/cancel/finish/approve/reject/close
│       ├── query/                    # search/count/export/detail (read-only)
│       ├── inbound/                  # validate/progress/execute REQ-GR
│       ├── outbound/
│       │   └── query/                # allocation/picking/lifecycle/variance/amendment/source
│       └── transfer/                 # claim/execution REQ-TRN
└── operation/
    ├── dto/
    ├── model/
    ├── repository/                   # JpaTest/custom SQL operation
    ├── handler/
    │   ├── process_save/
    │   └── workflow/
    └── service/
        ├── command/
        ├── workflow/
        ├── query/
        ├── execution/
        ├── inbound/                  # PUT_AWAY
        ├── outbound/                 # PICKING/movement/fulfillment
        └── transfer/                 # TRANSFER task/reference/movement
```

## 3. Di chuyển/chuẩn hoá các test đang có

Các test đang ở `request/service` hoặc `operation/service` nhưng test class chuyên
trách phải được chuyển (không đổi package production) như sau:

| Hiện tại | Đích |
|---|---|
| `request/service/WmsAutomaticPickingServiceTest` | `request/service/outbound/` |
| `request/service/WmsOutboundLifecycleServiceTest` | `request/service/outbound/` |
| `request/service/WmsOutboundVarianceServiceTest` | `request/service/outbound/` |
| `request/service/WmsTransferRequestExecutionServiceTest` | `request/service/transfer/` |
| `request/service/WmsRequestAllocationServiceTest` | `request/service/allocation/` |
| `operation/service/WmsPickingAvailabilityServiceTest` | `operation/service/outbound/` |
| `operation/service/PickingLocationMovementServiceTest` | `operation/service/outbound/` |
| `operation/service/TransferLocationMovementServiceTest` | `operation/service/transfer/` |

`wms/repository/custom/WmsCustomRepoSqlTest` phải tách thành test ở
`request/repository/custom` và `operation/repository/custom` theo repository thực
sự được kiểm tra. Không tạo test rỗng chỉ để đủ cây thư mục.

## 4. File test cần bổ sung, theo mức ưu tiên

### P0 — bảo toàn số lượng và trạng thái

- `request/service/inbound/WmsInboundRequestValidatorTest`
- `request/service/inbound/WmsInboundRequestProgressUpdaterTest`
- `request/service/inbound/WmsInboundRequestExecutionServiceTest`
- `request/service/outbound/WmsRequestAllocationServiceTest` (chuyển từ vị trí cũ)
- `request/service/outbound/WmsAutomaticPickingServiceTest` (chuyển và bổ sung concurrent pool)
- `request/service/outbound/WmsOutboundLifecycleServiceTest` (chuyển và bổ sung claim/release)
- `request/service/outbound/WmsOutboundAmendmentServiceTest`
- `request/service/outbound/WmsOutboundVarianceServiceTest` (chuyển)
- `request/service/outbound/query/WmsPickingSourceQueryServiceTest`
- `request/service/transfer/WmsTransferRequestExecutionServiceTest` (chuyển)
- `operation/service/execution/WmsTaskExecutionServiceTest`
- `operation/service/inbound/WmsPutAwayTaskServiceTest`
- `operation/service/outbound/WmsPickingTaskServiceTest`
- `operation/service/outbound/WmsPickingFulfillmentServiceTest`
- `operation/service/outbound/PickingLotTransactionServiceTest`
- `operation/service/outbound/PickingLocationMovementServiceTest` (chuyển)
- `operation/service/transfer/WmsTransferTaskServiceTest`
- `operation/service/transfer/WmsTransferReferenceValidatorTest`
- `operation/service/transfer/TransferLocationMovementServiceTest` (chuyển)

### P1 — facade, command, workflow, query và persistence

- `request/service/command/WmsRequestCommandServiceTest`
- `request/service/query/WmsRequestQueryServiceTest`
- `request/service/workflow/WmsRequestWorkflowServiceTest` (chuyển)
- `request/handler/workflow/InboundRequestWorkflowHandlerTest`
- `request/handler/process_save/InboundRequestProcessSaveHandlerTest`
- `request/handler/process_save/OutboundRequestProcessSaveHandlerTest`
- `operation/service/command/WmsTaskCommandServiceTest`
- `operation/service/query/WmsTaskQueryServiceTest`
- `operation/service/workflow/WmsTaskWorkflowServiceTest` (chuyển)
- `operation/handler/workflow/WmsTaskWorkflowHandlerTest`
- `operation/handler/process_save/TransferTaskProcessSaveHandlerTest`
- `request/repository/WmsRequestHeaderRepoJpaTest`, `WmsRequestLineRepoJpaTest`
- `operation/repository/WmsTaskRepoJpaTest`, `WmsTaskLineRepoJpaTest`

## 5. Ma trận bắt buộc theo luồng

| Luồng | Unit | Integration bắt buộc |
|---|---|---|
| REQ-GR → GR → PUT_AWAY | validate ref/remaining, partial, source location server-owned | hai task tranh GR; retry execute; item_location/history tăng đúng một lần |
| REQ-GI → reserve → PICKING → GI | bucket chính thức khác physical location, claim/release, policy DIRECT/LOCAL_WMS | hai request reserve; hai GI claim; post/retry không trừ kép |
| REQ-TRN → TRN → TRANSFER | claim parent/child, partial execution, reference source/target | retry idempotency; location move rồi posting đủ; cancel trước posting put-back |
| Amendment/variance/close | quantity invariant và rollback | simultaneous amendment/variance/post under Redis lock |

## 6. Cổng kiểm tra (quality gate)

1. `:service:compileTestJava`.
2. Unit WMS theo package `com.xdp.inv.wms`.
3. `:service:test` toàn module.
4. Nhóm `*IntegrationTest` dùng PostgreSQL/Redis trong profile CI.
5. Khi có migration/SQL native: repository test trên PostgreSQL, không chỉ H2.

Lưu ý hiện trạng 2026-07-29: cổng (1) đang bị chặn trước WMS bởi
`ErpMdModuleService` import `AccountForwardDTO` không tồn tại trong dependency
`accounting-share-v2`. Cần khôi phục tương thích dependency hoặc sửa import ngoài
phạm vi WMS trước khi Gradle có thể chạy bất kỳ test Java nào.
