package com.xdp.inv.handler.cancel_document.process;

/** Ngữ cảnh ngắn hạn để entrypoint POS yêu cầu hủy chỉ lưu tồn kho, chưa sync GL. */
public final class CancellationExecutionContext {
    private static final ThreadLocal<Boolean> SKIP_GL = ThreadLocal.withInitial(() -> false);

    private CancellationExecutionContext() {
    }

    public static boolean skipGl() {
        return Boolean.TRUE.equals(SKIP_GL.get());
    }

    public static void withoutGl(Runnable action) {
        boolean previous = skipGl();
        SKIP_GL.set(true);
        try {
            action.run();
        } finally {
            if (previous) SKIP_GL.set(true);
            else SKIP_GL.remove();
        }
    }
}
