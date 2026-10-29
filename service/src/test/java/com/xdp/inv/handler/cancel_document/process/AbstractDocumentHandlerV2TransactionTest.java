package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Ngăn entry point transactional bị đổi lại thành final làm Spring không tạo proxy được. */
class AbstractDocumentHandlerV2TransactionTest {

    @Test
    void transactionalEntryPointsAreOverridable() throws Exception {
        assertTransactionalAndOverridable("checkValidate", RequestContext.class, InvHeader.class);
        assertTransactionalAndOverridable("create", RequestContext.class, List.class, String.class);
        assertTransactionalAndOverridable("createAndApprove", RequestContext.class, List.class);
        assertTransactionalAndOverridable("approved", RequestContext.class, List.class);
    }

    private void assertTransactionalAndOverridable(String name, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Method method = AbstractDocumentHandlerV2.class.getMethod(name, parameterTypes);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
        assertThat(Modifier.isFinal(method.getModifiers())).isFalse();
        assertThat(Modifier.isPrivate(method.getModifiers())).isFalse();
    }
}
