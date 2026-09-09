/**
 * Xu ly vong doi serial cua Inventory Core.
 *
 * <h2>Luong dieu phoi</h2>
 * <pre>
 * Caller
 *   -> SerialFacade
 *   -> SerialOperationDispatcher
 *   -> GRSerialHandler | GISerialHandler | TransferSerialHandler
 *   -> dich vu draft, approve hoac reversal rieng cua tung nghiep vu
 * </pre>
 *
 * <p>Package {@code orchestration} la dau vao va bo dieu phoi chung. Facade nhan
 * transaction type va anh xa truc tiep GR, GI, TRANSFER vao operation cung ten.
 * Cac loai chua quan ly serial duoc bo qua tai vong doi thong thuong de
 * khong anh huong nghiep vu kho hien tai.</p>
 *
 * <p>Cac handler nam tai {@code handler.gr}, {@code handler.gi} va
 * {@code handler.transfer}; chi lam nhiem vu dieu huong. Xu ly nghiep vu nam tai
 * {@code service.gr}, {@code service.gi}, {@code service.transfer},
 * {@code service.import_data} va {@code service.support}. Phu thuoc giu mot chieu
 * orchestration -> handler -> service -> repository.</p>
 *
 * <p>{@code service.query} phuc vu cac API tra cuu read-only.
 * {@code service.validation} tra anh chup doi soat chung tu ma khong thay doi du
 * lieu. Controller giu ca base path {@code /wms/serial} va {@code /serial} trong
 * giai doan chuyen doi. {@code SerialService} legacy da duoc comment sau khi
 * khong con caller runtime.</p>
 *
 * <h2>Design pattern dang dung</h2>
 * <ul>
 *   <li>Facade: {@code SerialFacade} la mot cua vao cho caller.</li>
 *   <li>Strategy/Handler: moi operation co mot handler rieng, duoc registry chon
 *   tai runtime. Them luong moi khong sua caller.</li>
 *   <li>Dispatcher: kiem tra command/action roi giao cho handler phu hop.</li>
 *   <li>Template Method: {@code AbstractSerialLifecycleHandler} co dinh bon action
 *   chung, handler con chi gan service nghiep vu cua minh.</li>
 *   <li>Support service: gom quy tac that su dung chung nhu tai transaction, chon
 *   inventory va reservation; khong gom logic GR/GI/TRANSFER vao mot service lon.</li>
 * </ul>
 *
 * <h2>Vong doi chung</h2>
 * <ul>
 *   <li>{@code create}: tao serial hoac reservation DRAFT theo chung tu moi.</li>
 *   <li>{@code update}: can chinh lai DRAFT theo du lieu chung tu hien tai.</li>
 *   <li>{@code cancel}: xoa du lieu DRAFT; khong dao giao dich da duyet.</li>
 *   <li>{@code approve}: ghi nhan bien dong serial cung transaction voi ton kho.</li>
 * </ul>
 *
 * <h2>Quy tac theo nghiep vu</h2>
 * <ul>
 *   <li>GR tao serial master va history DRAFT. Khi duyet, master va history thanh
 *   ACTIVE, dong thoi tao serial inventory tai vi tri nhap.</li>
 *   <li>GI giu serial inventory bang history DRAFT. Khi duyet, xoa inventory co
 *   dieu kien va kich hoat dung reservation da giu.</li>
 *   <li>TRANSFER giu serial tai tung source lot. Khi duyet, kiem tra lai cap
 *   source-target, di chuyen inventory va kich hoat history bang batch.</li>
 *   <li>DOCUMENT-CANCEL cua GR va GI di qua {@code reverseDocuments}; TRANSFER
 *   khong co nghiep vu huy chung tu da duyet.</li>
 *   <li>Import serial nha cung cap la use case chung tai
 *   {@code service.import_data}, hien gan ma vao cac slot DRAFT cua GR va khong
 *   nam trong lifecycle handler.</li>
 * </ul>
 *
 * <h2>Vi du de hinh dung</h2>
 * <pre>
 * Mat hang PHONE, so luong 2, serial SN001 va SN002.
 *
 * GR:
 *   create  -> tao 2 master + 2 history DRAFT
 *   import  -> gan SN001, SN002 neu serial den tu nha cung cap
 *   approve -> master/history ACTIVE + 2 inventory tai KHO_A
 *
 * TRANSFER KHO_A -> KHO_B:
 *   create  -> giu SN001, SN002 bang history DRAFT, inventory van o KHO_A
 *   approve -> doi vi tri 2 inventory sang KHO_B + history ACTIVE
 *
 * GI tai KHO_B:
 *   create  -> giu SN001, SN002 bang history DRAFT
 *   cancel  -> xoa reservation, inventory van con tai KHO_B
 *   approve -> xoa 2 inventory + ghi history ACTIVE
 * </pre>
 *
 * <p>{@code cancel} chi huy phieu chua duyet. Huy GR/GI da duyet la nghiep vu
 * khac, di qua {@code reverseDocuments} de tao dau vet dao thay vi xoa lich su.</p>
 *
 * <h2>Du lieu va dong thoi</h2>
 * <p>Module chi dung ba bang {@code serial}, {@code serial_inventory} va
 * {@code inv_transaction_serial}. Tat ca doc/ghi so luong lon phai theo tap hoac
 * JDBC batch, khong goi database theo tung serial trong vong lap. JDBC lay
 * connection qua Spring de cung transaction voi JPA. Unique index, reservation
 * DRAFT va cap nhat inventory theo snapshot la cac lop bao ve race condition.
 * Loi serial phai duoc nem ra ngoai de rollback ca chung tu va ton kho.</p>
 */
package com.xdp.inv.serial;
