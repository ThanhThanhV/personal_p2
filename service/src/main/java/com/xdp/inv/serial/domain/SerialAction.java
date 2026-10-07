package com.xdp.inv.serial.domain;

/**
 * Hanh dong lifecycle do dispatcher chuyen den handler.
 * DRAFT la trang thai du lieu serial, khong phai mot phan cua ten action.
 */
public enum SerialAction {
    /** Tao master hoac reservation DRAFT cho chung tu moi. */
    CREATE,
    /** Can chinh du lieu DRAFT khi chung tu thay doi. */
    UPDATE,
    /** Huy du lieu DRAFT cua chung tu chua duyet. */
    CANCEL,
    /** Ghi bien dong serial khi chung tu duoc phe duyet. */
    APPROVE
}
