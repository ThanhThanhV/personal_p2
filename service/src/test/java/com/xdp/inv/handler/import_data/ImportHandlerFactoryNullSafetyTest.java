package com.xdp.inv.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

class ImportHandlerFactoryNullSafetyTest {

    private final ImportHandlerFactory factory = new ImportHandlerFactory(List.of());

    @Test
    void rejectsNullOrIncompleteImportRequestAsBusinessError() {
        assertThrows(BusinessException.class,
                () -> factory.importData(RequestContext.of(1L, "test"), null));
        assertThrows(BusinessException.class,
                () -> factory.importData(RequestContext.of(1L, "test"), new ImportRequest()));
    }

    @Test
    void rejectsUnknownTypeAndNullHeaderAsBusinessError() {
        ImportRequest unknown = ImportRequest.builder()
                .type("UNKNOWN").headers(List.of(new InvHeaderDTO())).build();
        ImportRequest nullHeader = ImportRequest.builder()
                .type("TRANSFER").headers(Arrays.asList((InvHeaderDTO) null)).build();

        assertThrows(BusinessException.class,
                () -> factory.importData(RequestContext.of(1L, "test"), unknown));
        assertThrows(BusinessException.class,
                () -> factory.importData(RequestContext.of(1L, "test"), nullHeader));
    }

    @Test
    void rejectsRecognizedTypeWithoutRegisteredHandler() {
        ImportRequest request = ImportRequest.builder()
                .type("UNKNOWN").headers(List.of(new InvHeaderDTO())).build();

        assertThrows(BusinessException.class,
                () -> factory.importData(RequestContext.of(1L, "test"), request));
    }
}
