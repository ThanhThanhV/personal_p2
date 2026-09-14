package com.xdp.inv.serial.handler;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;

import java.util.Set;

/**
 * Hop dong chung cua mot strategy xu ly serial.
 *
 * <p>Moi implementation dang ky dung mot operation. Registry dung
 * {@link #operation()} de chon handler; dispatcher chi goi
 * {@link #handle(SerialCommand)} sau
 * khi da kiem tra action nam trong {@link #supportedActions()}.</p>
 */
public interface SerialOperationHandler {

    /** Nhom nghiep vu ma handler nay chiu trach nhiem. */
    SerialOperation operation();

    /** Tap action handler cho phep thuc thi. */
    Set<SerialAction> supportedActions();

    /** Thuc thi command da duoc dispatcher kiem tra dau vao. */
    void handle(SerialCommand command);
}
