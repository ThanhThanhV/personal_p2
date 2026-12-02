package com.xdp.inv.mcp.tool;

import com.xdp.mcpcenter.starter.metadata.McpUserContextMeta;
import org.springframework.ai.mcp.annotation.context.MetaProvider;

import java.util.Map;

/**
 * Gắn vào metaProvider của từng McpTool đọc dữ liệu Kho để gateway yêu cầu danh tính người dùng.
 * Quyền site/kho và phạm vi công ty vẫn phải được kiểm tra tại lớp nghiệp vụ.
 * Class và constructor phải public vì Spring AI khởi tạo provider bằng reflection.
 */
public final class InvRequiredUserContextMeta implements MetaProvider {

    @Override
    public Map<String, Object> getMeta() {
        return Map.of(McpUserContextMeta.META_KEY, McpUserContextMeta.REQUIRED);
    }
}
