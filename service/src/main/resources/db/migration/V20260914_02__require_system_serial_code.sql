-- serial_code la dinh danh noi bo bat buoc cua moi master serial moi.
-- Du lieu cu co the con slot DRAFT do SerialService legacy tao voi hai ma null.
-- Khong tu sinh ma gia hoac xoa du lieu cu trong migration vi ma noi bo phai do
-- MD GenCode cap va viec xoa phai di qua luong reconcile cua chung tu.
--
-- NOT VALID bo qua viec quet cac dong legacy khi deploy, nhung PostgreSQL van
-- chan moi lenh INSERT/UPDATE tao dong moi co serial_code null. Sau khi don sach
-- legacy, migration tiep theo se VALIDATE va chuyen cot thanh NOT NULL vat ly.
ALTER TABLE scm_inv_service.serial
    ADD CONSTRAINT ck_serial_code_required
        CHECK (serial_code IS NOT NULL) NOT VALID;

COMMENT ON CONSTRAINT ck_serial_code_required ON scm_inv_service.serial IS
    'Chan master serial moi khong co ma noi bo; NOT VALID de cho phep doi soat du lieu legacy';
