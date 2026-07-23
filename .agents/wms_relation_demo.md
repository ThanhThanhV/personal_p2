# Ví dụ quan hệ dữ liệu WMS

## Yêu cầu nhập từ hai PO

WmsRequestHeader:

- code: REQ-GR-001
- type: REQ-GR

WmsRequestLine:

| id | item | quantity | refType | refHeaderCode | refId |
| --- | --- | ---: | --- | --- | ---: |
| 101 | ITEM-A | 60 | PO | PO-001 | 9001 |
| 102 | ITEM-A | 40 | PO | PO-002 | 9002 |

Header không lưu PO-001 hoặc PO-002. Quan hệ N:N nằm hoàn toàn ở line.

## GR tham chiếu request

Một hoặc nhiều InvTransaction của GR lưu refId trỏ đến WmsRequestLine được chọn. GR pipeline cộng executedQuantity theo request line và chặn vượt reqQuantity.

## Task cất hàng tham chiếu GR

WmsTask:

- code: TSK-PUT-001
- taskType: PUT_AWAY

WmsTaskLine:

| id | item | quantity | fromLocation | toLocation | refType | refHeaderCode | refId |
| --- | --- | ---: | --- | --- | --- | --- | ---: |
| 201 | ITEM-A | 70 | STAGING-01 | RACK-A-01 | GR | GR-001 | 5001 |
| 202 | ITEM-A | 30 | STAGING-02 | RACK-A-02 | GR | GR-002 | 5002 |

refId của task line trỏ trực tiếp InvTransaction nguồn. Khi submit và execute, tổng quantity của các task chưa hủy/từ chối phải không vượt quantity nguồn.

## Cập nhật vị trí đúng

Khi cất hàng từ STAGING-01 sang RACK-A-01:

1. Giảm ItemLocation nguồn.
2. Tăng ItemLocation đích.
3. Ghi DECREASE và INCREASE history.
4. Nếu nguồn bằng đích thì không thay đổi tổng tồn vị trí.

Phần chuyển hai vế này đang là hạng mục cần hoàn thiện trong code.

