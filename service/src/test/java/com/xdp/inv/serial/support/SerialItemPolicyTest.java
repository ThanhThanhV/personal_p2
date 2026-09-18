package com.xdp.inv.serial.support;

import com.xdp.inv.model.Item;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SerialItemPolicyTest {

    @Test
    void itemKhongBatSerialThiKhongDiVaoBatKyNguonNao() {
        Item item = Item.builder()
                .serialRequired(false)
                .serialSupplierRequired(true)
                .build();

        assertThat(SerialItemPolicy.requiresSerial(item)).isFalse();
        assertThat(SerialItemPolicy.usesSupplierSerial(item)).isFalse();
        assertThat(SerialItemPolicy.usesSystemSerial(item)).isFalse();
    }

    @Test
    void itemSupplierChiDungPoolDaImport() {
        Item item = Item.builder()
                .serialRequired(true)
                .serialSupplierRequired(true)
                .build();

        assertThat(SerialItemPolicy.usesSupplierSerial(item)).isTrue();
        assertThat(SerialItemPolicy.usesSystemSerial(item)).isFalse();
    }

    @Test
    void itemSystemDungMdGenCode() {
        Item item = Item.builder()
                .serialRequired(true)
                .serialSupplierRequired(false)
                .build();

        assertThat(SerialItemPolicy.usesSupplierSerial(item)).isFalse();
        assertThat(SerialItemPolicy.usesSystemSerial(item)).isTrue();
    }

}
