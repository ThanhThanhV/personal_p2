package com.xdp.inv.handler.import_data;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AbstractImportHandlerReferenceFallbackTest {

    private final TestImportHandler handler = new TestImportHandler();
    private final RequestContext context = RequestContext.of(1L, "test");

    @Test
    void loadsOnlyMissingCodesFromDatabase() {
        AtomicReference<Set<String>> databaseCodes = new AtomicReference<>();

        Map<String, String> result = handler.loadWithFallback(
                context,
                Set.of("ITEM-01", "ITEM-02"),
                () -> Map.of("ITEM-01", "client-item"),
                missingCodes -> {
                    databaseCodes.set(Set.copyOf(missingCodes));
                    return Map.of("ITEM-02", "database-item");
                });

        assertEquals(Set.of("ITEM-02"), databaseCodes.get());
        assertEquals(Map.of(
                "ITEM-01", "client-item",
                "ITEM-02", "database-item"), result);
    }

    @Test
    void loadsAllCodesFromDatabaseWhenClientFails() {
        AtomicReference<Set<String>> databaseCodes = new AtomicReference<>();

        Map<String, String> result = handler.loadWithFallback(
                context,
                Set.of("SITE-01", "SITE-02"),
                () -> {
                    throw new IllegalStateException("client unavailable");
                },
                missingCodes -> {
                    databaseCodes.set(Set.copyOf(missingCodes));
                    return Map.of("SITE-01", "database-site-1", "SITE-02", "database-site-2");
                });

        assertEquals(Set.of("SITE-01", "SITE-02"), databaseCodes.get());
        assertEquals(2, result.size());
    }

    @Test
    void doesNotCallClientOrDatabaseWhenCodesAreEmpty() {
        Map<String, String> result = handler.loadWithFallback(
                context,
                Set.of(),
                () -> {
                    throw new AssertionError("client must not be called");
                },
                missingCodes -> {
                    throw new AssertionError("database must not be called");
                });

        assertEquals(Map.of(), result);
    }

    @Test
    void handlesNullMapsReturnedByClientAndDatabase() {
        Map<String, String> result = handler.loadWithFallback(
                context,
                Set.of("WH-01"),
                () -> null,
                missingCodes -> null);

        assertEquals(Map.of(), result);
    }

    private static final class TestImportHandler extends AbstractImportHandler {

        @Override
        public ApplicationConstants.TransactionType getType() {
            return ApplicationConstants.TransactionType.GI;
        }

        @Override
        protected void saveBatchOtherAll(
                Connection connection, RequestContext context, RefTransactionResponse response
        ) {
            // Not used by reference fallback tests.
        }

        private <T> Map<String, T> loadWithFallback(
                RequestContext context,
                Set<String> requestedCodes,
                java.util.function.Supplier<Map<String, T>> clientLoader,
                java.util.function.Function<Set<String>, Map<String, T>> databaseLoader
        ) {
            return loadMapWithDbFallback(
                    context, "test", requestedCodes, clientLoader, databaseLoader);
        }
    }
}
