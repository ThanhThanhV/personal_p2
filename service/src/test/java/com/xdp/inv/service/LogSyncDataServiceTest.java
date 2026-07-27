package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.LogSyncDataRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LogSyncDataServiceTest {

    @Mock
    private LogSyncDataRepo logSyncDataRepo;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private LogSyncDataService service;

    @Test
    void saveLogPhaiFlushNgayTrongTransactionDocLap() throws Exception {
        LogSyncData log = LogSyncData.builder().id(1L).build();

        service.saveLog(log);

        verify(logSyncDataRepo).saveAndFlush(log);

        Method method = LogSyncDataService.class.getMethod("saveLog", LogSyncData.class);
        Transactional transactional = method.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }

}
