package com.xdp.inv.serial.query;

import com.xdp.inv.serial.domain.SerialLifecycleStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SerialLifecycleResolverTest {

    @Test
    void khongCoiActiveKhongTonLaHetKhoNeuLichSuCuoiKhongPhaiGiamTon() {
        assertThat(SerialLifecycleResolver.resolve("ACTIVE", 10L,
                false, false, "GR"))
                .isEqualTo(SerialLifecycleStatus.INCONSISTENT);
    }

    @Test
    void coiSerialLaHetKhoKhiLichSuCuoiLaGi() {
        assertThat(SerialLifecycleResolver.resolve("ACTIVE", 10L,
                false, false, "GI"))
                .isEqualTo(SerialLifecycleStatus.OUT_OF_STOCK);
    }

    @Test
    void supplierDraftChuaGanChungTuLaPreRegistered() {
        assertThat(SerialLifecycleResolver.resolve("DRAFT", null,
                false, false, null))
                .isEqualTo(SerialLifecycleStatus.PRE_REGISTERED);
    }

    @Test
    void masterCancelledNhungVanConTonLaDuLieuKhongNhatQuan() {
        assertThat(SerialLifecycleResolver.resolve("CANCELLED", 10L,
                true, false, "GR"))
                .isEqualTo(SerialLifecycleStatus.INCONSISTENT);
    }

    @Test
    void serialCuDaThayTheKhongConTonCoTrangThaiRieng() {
        assertThat(SerialLifecycleResolver.resolve("REPLACED", 10L,
                false, false, null))
                .isEqualTo(SerialLifecycleStatus.REPLACED);
    }
}
