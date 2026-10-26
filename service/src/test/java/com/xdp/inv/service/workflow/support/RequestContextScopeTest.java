package com.xdp.inv.service.workflow.support;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.*;

class RequestContextScopeTest {
    @Test
    void scopeLongNhauKhoiPhucDungContextVaTuBoSungThoiGianThieu() {
        RequestContext.clear();
        RequestContext thread = RequestContext.current();
        RequestContext outer = RequestContext.of(137L, "outer");
        outer.setRequestTime(null);
        RequestContext inner = RequestContext.of(138L, "inner");
        inner.setRequestTime(Instant.parse("2026-10-23T01:00:00Z"));
        try {
            Instant fallback;
            try (RequestContextScope ignored = RequestContextScope.open(outer)) {
                fallback = thread.getRequestTime();
                assertThat(fallback).isNotNull();
                try (RequestContextScope nested = RequestContextScope.open(inner)) {
                    assertThat(thread.getCompanyId()).isEqualTo(138L);
                    assertThat(thread.getRequester()).isEqualTo("inner");
                    assertThat(thread.getRequestTime()).isEqualTo(inner.getRequestTime());
                }
                assertThat(thread.getCompanyId()).isEqualTo(137L);
                assertThat(thread.getRequester()).isEqualTo("outer");
                assertThat(thread.getRequestTime()).isEqualTo(fallback);
            }
            assertThat(thread.getCompanyId()).isNull();
            assertThat(thread.getRequester()).isNull();
            assertThat(thread.getRequestTime()).isNull();
        } finally {
            RequestContext.clear();
        }
    }
}
