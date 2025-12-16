package com.xdp.scm_inv.sdk.cache;

import java.io.Serializable;

public interface CacheId<ID> extends Serializable {
    ID getId();
}
