package com.xdp.scm_inv.sdk.dto.pos;

import java.util.List;

public class PageResult<T> {
    private List<T> content;

    public List<T> getContent() {
        return content;
    }

    public void setContent(List<T> content) {
        this.content = content;
    }
}
