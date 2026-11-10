package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SerialPolicySnapshotSupportTest {

    @Test
    void phatHienItemDoiTuKhongQuanLySangQuanLySerial() {
        Fixture fixture = fixture();
        InvTransaction transaction = InvTransaction.builder().id(11L).itemId(21L).build();
        new SerialPolicySnapshot(1, false, SerialSourceType.SYSTEM.getValue(), false)
                .writeTo(transaction);
        when(fixture.transactionSupport.loadTransactions(137L, 1L))
                .thenReturn(List.of(transaction));
        when(fixture.transactionSupport.loadItems(any(), eq(List.of(transaction))))
                .thenReturn(Map.of(21L, ItemDTO.builder().id(21L).serialRequired(true)
                        .serialSupplierRequired(false).build()));
        when(fixture.transactionSupport.requireItem(
                org.mockito.ArgumentMatchers.eq(transaction), anyMap()))
                .thenAnswer(invocation -> ((Map<Long, ItemDTO>) invocation.getArgument(1)).get(21L));

        assertThat(fixture.support.hasCurrentPolicyChanged(
                RequestContext.of(137L, "test"), 1L)).isTrue();
    }

    @Test
    void dongBangCauHinhMoiNhatBangMotLenhBatch() {
        Fixture fixture = fixture();
        InvTransaction transaction = InvTransaction.builder().id(11L).itemId(21L).build();
        ItemDTO item = ItemDTO.builder().id(21L).serialRequired(true)
                .serialSupplierRequired(true).build();
        when(fixture.transactionSupport.loadTransactions(137L, 1L))
                .thenReturn(List.of(transaction));
        when(fixture.transactionSupport.loadItems(any(), eq(List.of(transaction))))
                .thenReturn(Map.of(21L, item));
        when(fixture.transactionSupport.requireItem(transaction, Map.of(21L, item)))
                .thenReturn(item);
        when(fixture.customRepository.updateSerialPolicySnapshots(
                org.mockito.ArgumentMatchers.any(), anyList())).thenReturn(1);

        fixture.support.captureCurrent(RequestContext.of(137L, "test"), 1L, true);

        ArgumentCaptor<List<InvTransaction>> captor = ArgumentCaptor.forClass(List.class);
        verify(fixture.customRepository).updateSerialPolicySnapshots(
                org.mockito.ArgumentMatchers.any(), captor.capture());
        assertThat(SerialPolicySnapshot.fromTransaction(captor.getValue().getFirst()))
                .contains(new SerialPolicySnapshot(
                        1, true, SerialSourceType.SUPPLIER.getValue(), true));
        verify(fixture.entityManager).detach(transaction);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void capNhatThieuSnapshotPhaiBaoDungLoiVaChanLuuPhieu(int affected) {
        Fixture fixture = fixture();
        InvTransaction first = InvTransaction.builder().id(11L).itemId(21L).build();
        InvTransaction second = InvTransaction.builder().id(12L).itemId(21L).build();
        List<InvTransaction> rows = List.of(first, second);
        ItemDTO item = ItemDTO.builder().id(21L).serialRequired(true)
                .serialSupplierRequired(false).build();
        when(fixture.transactionSupport.loadTransactions(137L, 1L)).thenReturn(rows);
        when(fixture.transactionSupport.loadItems(any(), eq(rows))).thenReturn(Map.of(21L, item));
        when(fixture.transactionSupport.requireItem(first, Map.of(21L, item))).thenReturn(item);
        when(fixture.transactionSupport.requireItem(second, Map.of(21L, item))).thenReturn(item);
        when(fixture.customRepository.updateSerialPolicySnapshots(
                org.mockito.ArgumentMatchers.any(), anyList())).thenReturn(affected);

        assertThatThrownBy(() -> fixture.support.captureCurrent(
                RequestContext.of(137L, "test"), 1L, false))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(
                                ValidationCode.serial_validate_policy_snapshot_update_failed.getCode()));
    }

    @Test
    void loiSnapshotCoMaSoVaThongBaoSoDongBangBaNgonNgu() throws Exception {
        ValidationCode code = ValidationCode.serial_validate_policy_snapshot_update_failed;
        assertThat(code.getCode()).matches("\\d+");
        for (String resource : List.of("language/message.properties",
                "language/message_vi.properties", "language/message_lo.properties")) {
            Properties messages = new Properties();
            try (var stream = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(stream).as(resource).isNotNull();
                messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            String template = messages.getProperty(code.getMsg());
            assertThat(template).as(resource).isNotBlank().contains("{0}", "{1}");
            assertThat(MessageFormat.format(template, 1, 2)).as(resource)
                    .contains("1/2").doesNotContain("{0}", "{1}");
        }
    }

    @Test
    void huyChungTuSaoChepSnapshotNguonVaKhongDocItemHienTai() {
        Fixture fixture = fixture();
        InvTransaction source = InvTransaction.builder().id(11L).itemId(21L).build();
        new SerialPolicySnapshot(1, true, SerialSourceType.SUPPLIER.getValue(), true)
                .writeTo(source);
        InvTransaction cancel = InvTransaction.builder()
                .id(12L).itemId(21L).refId(11L).build();
        when(fixture.transactionSupport.loadTransactions(137L, 2L))
                .thenReturn(List.of(cancel));
        when(fixture.transactionRepository.findAllByCompanyIdAndIdIn(137L, java.util.Set.of(11L)))
                .thenReturn(List.of(source));
        when(fixture.customRepository.updateSerialPolicySnapshots(
                org.mockito.ArgumentMatchers.any(), anyList())).thenReturn(1);

        fixture.support.captureFromSource(RequestContext.of(137L, "test"), 2L);

        assertThat(SerialPolicySnapshot.fromTransaction(cancel))
                .contains(new SerialPolicySnapshot(
                        1, true, SerialSourceType.SUPPLIER.getValue(), true));
        verify(fixture.transactionSupport, org.mockito.Mockito.never())
                .loadItems(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void huyChungTuLegacySuyRaQuanLySerialTuHistoryActive() {
        Fixture fixture = fixture();
        InvTransaction source = InvTransaction.builder().id(11L).itemId(21L).build();
        InvTransaction cancel = InvTransaction.builder()
                .id(12L).itemId(21L).refId(11L).build();
        when(fixture.transactionSupport.loadTransactions(137L, 2L))
                .thenReturn(List.of(cancel));
        when(fixture.transactionRepository.findAllByCompanyIdAndIdIn(137L, java.util.Set.of(11L)))
                .thenReturn(List.of(source));
        when(fixture.serialTransactionRepository.findByCompanyIdAndTransactionIdInAndState(
                137L, java.util.Set.of(11L), "ACTIVE"))
                .thenReturn(List.of(SerialTransaction.builder().transactionId(11L).build()));
        when(fixture.customRepository.updateSerialPolicySnapshots(
                org.mockito.ArgumentMatchers.any(), anyList())).thenReturn(1);

        fixture.support.captureFromSource(RequestContext.of(137L, "test"), 2L);

        assertThat(SerialPolicySnapshot.fromTransaction(cancel))
                .get().extracting(SerialPolicySnapshot::required).isEqualTo(true);
    }

    private static <K, V> Map<K, V> anyMap() {
        return org.mockito.ArgumentMatchers.anyMap();
    }

    private Fixture fixture() {
        SerialTransactionSupport transactionSupport = mock(SerialTransactionSupport.class);
        InvTransactionRepo transactionRepository = mock(InvTransactionRepo.class);
        SerialTransactionRepo serialTransactionRepository = mock(SerialTransactionRepo.class);
        InvTransactionCustomRepo customRepository = mock(InvTransactionCustomRepo.class);
        EntityManager entityManager = mock(EntityManager.class);
        return new Fixture(
                new SerialPolicySnapshotSupport(
                        transactionSupport, transactionRepository,
                        serialTransactionRepository, customRepository, entityManager),
                transactionSupport, transactionRepository,
                serialTransactionRepository, customRepository, entityManager);
    }

    private record Fixture(
            SerialPolicySnapshotSupport support,
            SerialTransactionSupport transactionSupport,
            InvTransactionRepo transactionRepository,
            SerialTransactionRepo serialTransactionRepository,
            InvTransactionCustomRepo customRepository,
            EntityManager entityManager
    ) {
    }
}
