-- Quy hoach ba bang serial cung tien to: serial, serial_inventory, serial_transaction.
-- Bang nay vua giu reservation DRAFT, vua giu lich su ACTIVE nen khong dat ten serial_history.

ALTER TABLE scm_inv_service.inv_transaction_serial
    RENAME TO serial_transaction;

ALTER TABLE scm_inv_service.serial_transaction
    RENAME CONSTRAINT inv_transaction_serial_pkey TO serial_transaction_pkey;

ALTER INDEX scm_inv_service.idx_inv_transaction_serial_header_state
    RENAME TO idx_serial_transaction_header_state;

ALTER INDEX scm_inv_service.idx_inv_transaction_serial_transaction_state
    RENAME TO idx_serial_transaction_transaction_state;

ALTER INDEX scm_inv_service.idx_inv_transaction_serial_reservation
    RENAME TO idx_serial_transaction_reservation;

ALTER INDEX scm_inv_service.uk_inv_transaction_serial_draft_reservation
    RENAME TO uk_serial_transaction_draft_reservation;

ALTER INDEX scm_inv_service.idx_inv_transaction_serial_lifecycle
    RENAME TO idx_serial_transaction_lifecycle;
