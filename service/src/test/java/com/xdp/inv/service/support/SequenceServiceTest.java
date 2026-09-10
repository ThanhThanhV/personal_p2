/* Legacy: test cua local sequence cu, duoc rao cung SequenceService de giu lich su.
package com.xdp.inv.service.support;

import com.xdp.inv.repository.custom.SystemSequenceCustomRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SequenceServiceTest {

    @Mock
    SystemSequenceCustomRepo repository;

    @InjectMocks
    SequenceService service;

    @Test
    void allocatesWholeSerialRangeWithOneAtomicCall() {
        when(repository.allocateRange(137L, "serial_", 1_000))
                .thenReturn(1_010L);

        List<String> codes = service.nextSerialCodes(137L, "serial_", 1_000);

        assertThat(codes).hasSize(1_000);
        assertThat(codes.getFirst()).isEqualTo("serial_000011");
        assertThat(codes.getLast()).isEqualTo("serial_001010");
        verify(repository).allocateRange(137L, "serial_", 1_000);
    }

    @Test
    void zeroQuantityDoesNotAccessDatabase() {
        assertThat(service.nextSerialCodes(137L, "serial_", 0)).isEmpty();

        verify(repository, org.mockito.Mockito.never())
                .allocateRange(org.mockito.ArgumentMatchers.anyLong(),
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyInt());
    }
}
*/
