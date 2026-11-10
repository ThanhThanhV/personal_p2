package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SerialPolicySnapshotTest {

    @Test
    void ghiVaDocSnapshotKhongLamMatDataKhac() {
        InvTransaction transaction = InvTransaction.builder()
                .data(new java.util.LinkedHashMap<>(java.util.Map.of("other", "value")))
                .build();
        SerialPolicySnapshot snapshot = new SerialPolicySnapshot(
                1, true, SerialSourceType.SUPPLIER.getValue(), true);

        snapshot.writeTo(transaction);

        assertThat(transaction.getData()).containsEntry("other", "value");
        assertThat(SerialPolicySnapshot.fromTransaction(transaction))
                .contains(snapshot);
    }

    @Test
    void approveUuTienSnapshotThayViCauHinhItemHienTai() {
        ItemDTO itemDaTatSerial = ItemDTO.builder().serialRequired(false).build();
        InvTransaction transaction = InvTransaction.builder().build();
        new SerialPolicySnapshot(
                1, true, SerialSourceType.SYSTEM.getValue(), true)
                .writeTo(transaction);

        assertThat(SerialItemPolicy.requiresSerial(itemDaTatSerial)).isFalse();
        assertThat(SerialItemPolicy.requiresSerialForExecution(
                transaction, false)).isTrue();
    }

    @Test
    void duLieuCuChuaCoSnapshotChiSuyRaTuHistoryTrongDb() {
        assertThat(SerialItemPolicy.requiresSerialForExecution(
                InvTransaction.builder().build(), true)).isTrue();
        assertThat(SerialItemPolicy.requiresSerialForExecution(
                InvTransaction.builder().build(), false)).isFalse();
    }
}
