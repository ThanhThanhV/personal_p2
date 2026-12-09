package com.xdp.inv.controller;

import com.xdp.inv.config.ThreadPoolConfig;
import com.xdp.inv.service.backdate.BackdatedInventoryDispatcher;
import com.xdp.inv.service.backdate.BackdatedInventoryQueue;
import com.xdp.inv.service.backdate.BackdatedInventoryWorker;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class BackdatedInventoryControllerTest {

    @Test
    void retryReturnsBeforeTheBackgroundReplayFinishes() throws Exception {
        BackdatedInventoryWorker worker = mock(BackdatedInventoryWorker.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> {
            started.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Test did not release replay");
            }
            return null;
        }).when(worker).drain(137L);
        try (ExecutorService background = new ThreadPoolConfig().inventoryReplayPool();
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            BackdatedInventoryDispatcher dispatcher = new BackdatedInventoryDispatcher(
                    mock(TenantManager.class), worker, mock(BackdatedInventoryQueue.class), background);
            BackdatedInventoryController controller = new BackdatedInventoryController(worker, dispatcher);
            try {
                Future<ResponseEntity<?>> response = requests.submit(() -> controller.retry(137L, "tester", 9001L));
                assertThat(started.await(3, TimeUnit.SECONDS)).isTrue();
                assertThat(response.get(3, TimeUnit.SECONDS).getStatusCode().is2xxSuccessful()).isTrue();
                assertThat(release.getCount()).isEqualTo(1);
                verify(worker).retry(argThat((RequestContext context) -> context.getCompanyId().equals(137L)
                        && "tester".equals(context.getRequester())), eq(9001L));
            } finally {
                release.countDown();
            }
        }
    }
}
