package com.xdp.inv.serial.domain;

/**
 * Trang thai tong hop de van hanh theo doi mot serial trong suot vong doi.
 *
 * <p>Trang thai nay khong duoc luu thanh cot rieng. He thong tong hop tu master
 * {@code serial}, ton hien tai {@code serial_inventory} va cac giao dich trong
 * {@code serial_transaction}.</p>
 */
public enum SerialLifecycleStatus {

    /**
     * Master supplier da duoc import truoc nhung chua gan vao GR hoac ADJ-IN.
     * Luc nay master o trang thai DRAFT, chua co source transaction, history va inventory.
     */
    PRE_REGISTERED,

    /**
     * Serial da gan vao mot chung tu tang ton dang DRAFT nhung chua duoc phe duyet.
     * Master va history da ton tai, inventory chi duoc tao khi approve thanh cong.
     */
    PENDING_RECEIPT,

    /**
     * Serial dang ton tai hop le tai mot lot, site, kho va vi tri hien tai.
     * Master o trang thai ACTIVE, co dung mot inventory va khong bi phieu giam ton
     * hoac dieu chuyen DRAFT giu.
     */
    IN_STOCK,

    /**
     * Serial van con inventory nhung dang bi GI, GI-RET, ADJ-OUT hoac TRANSFER DRAFT giu.
     * Trang thai nay ngan hai chung tu cung su dung mot serial tai cung thoi diem.
     */
    RESERVED,

    /**
     * Serial da hoan tat nghiep vu giam ton va khong con inventory hien tai.
     * Chi ket luan trang thai nay khi master ACTIVE va history ACTIVE cuoi la GI,
     * GI-RET hoac ADJ-OUT; khong chi dua vao viec inventory khong ton tai.
     */
    OUT_OF_STOCK,

    /**
     * Serial cu da duoc thay bang mot serial moi tai cung vi tri ton.
     * Master khong con inventory nhung lich su van giu quan he cu-moi de truy vet.
     */
    REPLACED,

    /**
     * Master da bi dao boi DOCUMENT-CANCEL cua GR va khong con inventory.
     * TRANSFER, ADJ-IN va ADJ-OUT khong su dung trang thai nay.
     */
    CANCELLED,

    /**
     * Master, history va inventory khong tao thanh mot vong doi hop le.
     * Vi du master DRAFT nhung da co inventory, hoac master ACTIVE khong co inventory
     * trong khi history ACTIVE cuoi khong phai mot nghiep vu giam ton.
     */
    INCONSISTENT
}
