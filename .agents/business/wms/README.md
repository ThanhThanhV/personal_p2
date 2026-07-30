# Bộ tài liệu vận hành kho WMS

> Phiên bản tài liệu: 2026-07-29
> Phạm vi hiện tại: nhập kho, cất hàng, yêu cầu xuất kho, giữ hàng, lấy hàng và xuất kho.  
> Điều chuyển đang ở giai đoạn phân tích/thiết kế; kiểm kê chưa thuộc phạm vi triển khai.

## 1. Bắt đầu từ đâu?

| Người đọc | Tài liệu nên đọc trước | Mục đích |
|---|---|---|
| BA, Tech Lead | [Tổng quan WMS](overview/wms_master_specification.md) | Hiểu kiến trúc, thuật ngữ, trạng thái và ranh giới nghiệp vụ |
| Dev backend | [Kiến trúc service WMS](overview/wms_service_architecture.md) | Biết facade, command, workflow, query, execution và package nghiệp vụ cần sửa |
| Dev Web/Mobile | [Inbound API](api/wms_inbound_api_guide.md), [Outbound API](api/wms_outbound_api_guide.md) | Tra API theo từng màn hình: list, create, update, delete, detail, workflow, tham chiếu |
| Dev/Tester cần hiểu dữ liệu | [Luồng dữ liệu Inbound](flows/wms_inbound_flow_and_data.md), [Luồng thực thi Outbound](flows/wms_outbound_execution_model.md) | Theo một ví dụ xuyên suốt và xem bản ghi thay đổi tại từng bảng |
| Tester | [Kịch bản kiểm thử](testing/wms_test_scenarios.md) | Kiểm tra luồng đúng, luồng lỗi, số lượng và xử lý đồng thời |
| Dev tích hợp | [Danh mục API](api/wms_api_catalog.md) | Tra toàn bộ endpoint WMS, CRUD, payload, trạng thái và tác động dữ liệu |
| Dev cấu hình workflow | [Chuẩn API phê duyệt WMS](api/wms_workflow_api_standard.md) | Cấu hình gửi duyệt, hủy yêu cầu duyệt và callback hoàn thành giống InvHeader |
| DevOps/Release | [Bàn giao triển khai](deployment/wms_deployment_handover.md) | Cấu hình Layer 2, migration, Redis và smoke test |
| BA/Dev nghiên cứu điều chuyển | [TRN hiện tại và phương án WMS](flows/wms_transfer_current_and_proposed.md) | Hiểu flow TRN, lô/giá/tồn, khoảng trống hiện tại và bốn phase đề xuất |

### Cấu trúc thư mục

```text
wms/
├── README.md
├── overview/
│   └── wms_master_specification.md
│   └── wms_service_architecture.md
├── api/
│   ├── wms_api_catalog.md
│   ├── wms_workflow_api_standard.md
│   ├── wms_inbound_api_guide.md
│   └── wms_outbound_api_guide.md
├── flows/
│   ├── wms_inbound_flow_and_data.md
│   ├── wms_outbound_execution_model.md
│   ├── wms_outbound_flow_and_data.md (ví dụ lịch sử đang chuyển đổi)
│   └── wms_transfer_current_and_proposed.md
├── testing/
│   └── wms_test_scenarios.md
└── deployment/
    └── wms_deployment_handover.md
```

- `overview`: tổng quan kiến trúc và quy tắc nghiệp vụ.
- `api`: hợp đồng API, payload và danh mục endpoint.
- `flows`: ví dụ xuyên suốt và dữ liệu thay đổi theo bảng.
- `testing`: test case và checklist đối soát.
- `deployment`: cấu hình, migration và bàn giao môi trường.

## 2. Bản đồ nghiệp vụ

```mermaid
flowchart LR
    subgraph IN["Inbound"]
        RGR["Yêu cầu nhập kho<br/>REQ-GR"]
        GR["Nhập kho<br/>GR"]
        PA["Cất hàng<br/>PUT_AWAY"]
        RGR --> GR --> PA
    end

    subgraph OUT["Outbound"]
        RGI["Yêu cầu xuất kho<br/>REQ-GI"]
        RSV["Giữ hàng<br/>Reservation"]
        PK["Lấy hàng<br/>PICKING"]
        GI["Phiếu xuất kho<br/>GI"]
        POST["Ghi sổ xuất kho"]
        RGI --> RSV --> PK --> GI --> POST
    end

    PA -. "Tồn theo vị trí, lot" .-> RSV
```

Điểm cần nhớ:

- GR ghi tăng tồn kho; cất hàng chỉ xác nhận hoặc di chuyển hàng đến vị trí lưu trữ, không nhập kho lần hai.
- REQ-GI giữ hàng khi gọi `start-request`; sau approve, PICKING lấy theo `item_location`.
  GI được tạo sau và claim đúng lượng Picking chưa xuất, không giữ trùng lần hai.
- Lấy hàng diễn ra trước khi ghi sổ GI. Màn hình lấy hàng là nơi nhân viên quét vị trí, lot và số lượng thực tế.
- Không phải mọi GI đều phải lấy hàng. GI từ `REQ-GI` và GI trực tiếp của Inventory dùng
  `LOCAL_WMS`; GI tích hợp PO/SO/POS mặc định giữ luồng `DIRECT`, trừ khi nguồn gửi
  `data.wmsExecutionMode=LOCAL_WMS`.
- `syncAuto=true` nghĩa là nguồn đã thực thi xuất kho: không tạo thêm REQ-GI/PICKING.
  `DOCUMENT-CANCEL` là chứng từ đảo của Inventory Core và không sinh PICKING.
- `item_warehouse` là tồn chính thức được GR/GI/TRN thay đổi; `item_location` là tồn vật lý
  do PUT_AWAY/PICKING thay đổi. PUT_AWAY không được sinh TRN để đổi tồn chính thức.
- REQ-GI phải chọn đúng bucket `item_warehouse`: cấp kho để location trống, cấp vị trí
  chọn đúng vị trí tồn chính thức. Vị trí cất hàng chỉ được chọn/quét tại PICKING qua
  `locationOptions`; backend không fallback từ vị trí cất sang tồn cấp kho.
- GR không trực tiếp tạo `item_location`; PUT_AWAY luôn cộng tồn vật lý tại đích và
  không trừ location tham chiếu trên GR. Backend tự lấy `fromLocationId` từ transaction GR.
- `putAwayCreationMode=AUTO_CREATE` chạy sau commit duyệt GR; task tự hoàn tất khi GR
  có đủ location làm đích mặc định, còn thiếu location thì giữ `NEW` để chọn đích.
- `pickingCreationMode=AUTO_CREATE` chạy sau commit duyệt `REQ-GI`, không chạy sau GI.
  GI chỉ claim/issue Picking đã sinh từ request.
- Khi tắt Warehouse Logistics nhưng vẫn bật Request Planning + Allocation, REQ-GI vẫn
  giữ tồn và GI claim trực tiếp reservation; không sinh hoặc yêu cầu Picking. Nếu tắt
  Allocation thì REQ-GI không được gửi duyệt.
- Hủy GI từ REQ-GI chỉ hoàn claim và giữ Picking/staging của request để xuất tiếp. Hủy
  GI trực tiếp `LOCAL_WMS` mới hủy Picking do GI sở hữu và put-back khi dùng
  `MOVE_TO_STAGING`.
- API danh sách tham chiếu chỉ trả chứng từ còn số lượng khả dụng. Khi lưu, backend luôn kiểm tra lại để chống dữ liệu màn hình đã cũ.
- Màn Picking dùng `available-picking/**`; màn GI dùng `available-outbound/**`. Các API nguồn trả cả lượng đã kéo/đã lấy/đã claim/còn lại và join trực tiếp ID/code từ master-data.
- Một dòng REQ-GI trả `locationOptions` từ `item_location`. Khi sinh Picking, không body nghĩa là backend tự chia vị trí; body `lines[]` cho phép Web/Mobile chọn vị trí/lô/số lượng và tạo nhiều task line từ cùng một request line.
- Các endpoint Picking từ GI cũ (`/wms/task/generate-picking/{giCode}` và `/wms/task/available-picking/**`) đã được rào code (commented out / bỏ khỏi controller).

## 3. Nguồn sự thật

Tài liệu này mô tả cách dùng phiên bản API hiện có trong mã nguồn. Khi tài liệu và Swagger khác nhau:

1. Kiểm tra đúng phiên bản triển khai.
2. Lấy DTO và controller của phiên bản đó làm nguồn kỹ thuật cuối cùng.
3. Cập nhật lại tài liệu trong cùng pull request thay đổi API.

Không sao chép tài liệu này sang thư mục khác. Hãy liên kết về đây để tránh sai lệch.

## 4. Phân tách tài liệu theo mục đích

| Phần nghiệp vụ | Hợp đồng API theo màn hình | Luồng và dữ liệu mẫu |
|---|---|---|
| REQ-GR → GR → PUT_AWAY | [WMS Inbound API Guide](api/wms_inbound_api_guide.md) | [WMS Inbound Flow and Data](flows/wms_inbound_flow_and_data.md) |
| REQ-GI → reservation → PICKING → GI → issue | [WMS Outbound API Guide](api/wms_outbound_api_guide.md) | [WMS Outbound Execution Model](flows/wms_outbound_execution_model.md) |
| REQ-TRN → TRN → TRANSFER | [WMS Transfer API Guide](api/wms_transfer_api_guide.md) | [WMS Transfer Flow and Data](flows/wms_transfer_flow_and_data.md) |

Ba file API Guide trả lời câu hỏi “màn hình phải gọi API nào, truyền gì và
nhận gì”. Ba file Flow and Data trả lời câu hỏi “sau mỗi thao tác, nghiệp vụ đi
tiếp ra sao và bảng nào có bản ghi gì”.
