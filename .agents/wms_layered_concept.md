# Khái niệm WMS ba layer

## Layer 1 - Physical stock and accounting

Bao gồm GR, GI, TRN và ADJ. Đây là nguồn sự thật của tồn cấp kho, lot, giá vốn và hạch toán. Layer 1 vẫn hoạt động bình thường khi WMS tắt.

## Layer 2 - Warehouse logistics

Bao gồm PUT_AWAY, PICKING, TRANSFER, AUDIT và allocation. Layer này quản lý thao tác vật lý và tồn theo vị trí.

PUT_AWAY tham chiếu các InvTransaction nhập kho ở WmsTaskLine.refId. Một task có thể dùng nhiều giao dịch từ nhiều phiếu. Vị trí GR là vị trí nguồn nếu có; vị trí đích có thể được chọn khi lập task hoặc thay đổi khi execute.

## Layer 3 - Request planning

Bao gồm REQ-GR, REQ-GI, REQ-TRN và REQ-ADJ. Request không trực tiếp thay đổi tồn. WmsRequestLine tham chiếu PO hoặc nguồn ngoài bằng refType, refHeaderCode và refId.

## Các cấu hình công ty

| Cấu hình | Hành vi |
| --- | --- |
| Chỉ Layer 1 | Dùng phiếu kho hiện tại |
| Layer 1 + 2 | Phiếu kho và tác vụ WMS |
| Layer 1 + 3 | Yêu cầu và phiếu kho |
| Layer 1 + 2 + 3 | Đầy đủ yêu cầu, vận hành và hạch toán |

## Ranh giới dữ liệu

- Header không chứa item/site/warehouse/location/reference.
- Line chứa dữ liệu nghiệp vụ chi tiết.
- Request/task chỉ lập kế hoạch và vận hành.
- InvHeader/InvTransaction là chứng từ kho Layer 1.
- ItemWarehouse là tồn cấp kho.
- ItemLocation là tồn cấp vị trí.

