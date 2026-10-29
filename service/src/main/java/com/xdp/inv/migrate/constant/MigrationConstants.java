package com.xdp.inv.migrate.constant;

import java.math.MathContext;

/**
 * Từ điển hằng số dùng chung của toàn bộ migration INV.
 *
 * <p>Service không tự khai báo lại transaction type, command, allocation state,
 * accounting side hoặc rollback mode. Việc tập trung tại đây giúp các luồng
 * GR/GR-PO/GI/TRANSFER/WAC dùng cùng một hợp đồng dữ liệu.</p>
 */
public final class MigrationConstants {

    private MigrationConstants() {
    }

    public static final MathContext DECIMAL_CONTEXT = MathContext.DECIMAL128;

    public static final class TransactionType {
        public static final String GR = "GR";
        public static final String GR_PO = "GR-PO";
        public static final String GI = "GI";
        public static final String GI_RETURN = "GI-RET";
        public static final String TRANSFER = "TRANSFER";

        private TransactionType() {
        }
    }

    public static final class Command {
        public static final String INCREASE = "INCREASE";
        public static final String DECREASE = "DECREASE";

        private Command() {
        }
    }

    public static final class ReferenceType {
        public static final String GR = TransactionType.GR;
        public static final String DOCUMENT_CANCEL = "DOCUMENT-CANCEL";

        private ReferenceType() {
        }
    }

    public static final class TransactionDirection {
        public static final String IN = "IN";

        private TransactionDirection() {
        }
    }

    public static final class PairSide {
        public static final String SOURCE = "source";
        public static final String TARGET = "target";

        private PairSide() {
        }
    }

    public static final class InventoryEntityType {
        public static final String ITEM_SITE = "ITEM_SITE";
        public static final String ITEM_WAREHOUSE = "ITEM_WAREHOUSE";
        public static final String LOT = "LOT";

        private InventoryEntityType() {
        }
    }

    public static final class Application {
        public static final String PO_SERVICE = "scm-po-service";
        public static final String INV_SERVICE = "scm-inv-service";

        private Application() {
        }
    }

    public static final class Allocation {
        public static final String TYPE_GI = "GI";
        public static final String HOLD = "HOLD";
        public static final String CONFIRMED = "CONFIRMED";
        public static final String RELEASED = "RELEASED";
        public static final String CANCELLED = "CANCELLED";

        private Allocation() {
        }
    }

    public static final class RollbackMode {
        public static final String KEEP_FOR_REAPPROVAL = "KEEP_FOR_REAPPROVAL";
        public static final String DELETE_DOCUMENT = "DELETE_DOCUMENT";

        private RollbackMode() {
        }

        public static String of(boolean keepDocument) {
            return keepDocument ? KEEP_FOR_REAPPROVAL : DELETE_DOCUMENT;
        }
    }

    public static final class AccountingSide {
        public static final String DEBIT = "DEBIT";
        public static final String CREDIT = "CREDIT";

        private AccountingSide() {
        }
    }

    public static final class MigrationMethod {
        public static final String MIGRATION = "MIGRATION";
        public static final String SYNC = "SYNC";
        public static final String ROLLBACK = "ROLLBACK";
        public static final String RETRY_BATCH = "RETRY_BATCH";

        private MigrationMethod() {
        }
    }

    public static final class ResultState {
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";

        private ResultState() {
        }
    }

    public static final class PricingPipeline {
        public static final String GI_CANONICAL_SAVE = "GI_CANONICAL_SAVE";
        public static final String GI_CANONICAL_SAVE_AND_APPROVE =
                "GI_CANONICAL_SAVE_AND_APPROVE";

        private PricingPipeline() {
        }
    }
}
