package com.xdp.inv.mcp.utils;

import com.xdp.inv.mcp.dto.InvChatDocument.PostingState;
import com.xdp.inv.mcp.dto.InvChatDocument.WorkScope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

/**
 * Quy tắc thuần của adapter chat; không ghi marker hoặc thay đổi rule workflow.
 */
public final class InvDocumentUtils {
    private InvDocumentUtils() {
    }

    /**
     * Giữ onlyCreatedByMe cũ; bộ lọc mâu thuẫn bị từ chối thay vì âm thầm bỏ điều kiện.
     */
    public static int statusWork(WorkScope scope, boolean onlyCreatedByMe) {
        if (onlyCreatedByMe && scope != null && scope != WorkScope.VISIBLE && scope != WorkScope.MY_REQUESTS) {
            throw InvToolProblem.invalid();
        }
        WorkScope selected = onlyCreatedByMe ? WorkScope.MY_REQUESTS : scope == null ? WorkScope.VISIBLE : scope;
        return switch (selected) {
            case VISIBLE -> -1;
            case MY_REQUESTS -> 0;
            case MY_PENDING -> 1;
            case MY_PROCESSED -> 2;
        };
    }

    /**
     * Core/legacy thiếu marker phải NOT_CONFIRMED; APPROVED riêng lẻ chưa chứng minh posting.
     */
    public static PostingState postingState(InvHeader header) {
        if (header.isPostedGoodsIssue() || header.isPostedTransfer()) {
            return PostingState.POSTED;
        }
        if (header.isReleasedGoodsIssue() || header.isReleasedTransfer()) {
            return PostingState.AWAITING_EXECUTION;
        }
        if ((TransactionType.TRANSFER.getValue().equals(header.getTransaction())
                || TransactionType.TRN.getValue().equals(header.getTransaction()))
                && InvHeader.WMS_TRANSFER_CANCELLED.equals(header.getWmsTransferExecutionState())) {
            return PostingState.CANCELLED_BEFORE_POSTING;
        }
        return PostingState.NOT_CONFIRMED;
    }
}
