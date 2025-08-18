package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.Item;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ItemCodeGenerator extends AbstractCodeGenerator {

    @Override
    public String getPattern() {
        return getCodeGenerator().getPattern();
    }

    @Override
    public String getEntity() {
        return Item.class.getSimpleName();
    }

    @Override
    public String generateCode(RequestContext requestContext, Map<String, Object> params) {
        return parseCodePattern(getSeq(), params);
    }

    public Long getSeq() {
        return currentSeq.incrementAndGet();
    }

    @Override
    public String getDefaultPattern() {
        return "{TYPE}-{GROUP}-{YYYY}{MM}{DD}-{SEQ}";
    }

}
