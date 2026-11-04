package com.xdp.inv.controller;

import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.handler.import_data.dto.ImportRequest;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm schema thật để client không dùng nhầm payload tìm kiếm hoặc hiểu sai kết quả có lỗi là đã lưu. */
class InventoryDocumentSwaggerContractTest {

    @Test
    void publicLineSchemaExplainsPayloadDatabaseKeysAndHidesBackendState() {
        Schema<?> lines = schema(TransactionRequest.class);
        assertThat(property(lines, "transactions").getDescription()).contains("khác lô", "locationId trống/0");
        assertThat(property(lines, "deleteIds").getDescription()).contains("các dòng không gửi sửa/xóa");
        assertThat(property(lines, "showError").getDescription()).contains("checkId", "rollback");
        assertThat(lines.getProperties()).doesNotContainKey("postableAccountCodes");
        assertThat(schema(InvRequest.class).getProperties()).doesNotContainKey("lotItem");
        assertThat(property(schema(InvTransactionDTO.class), "checkId").getDescription())
                .contains("infoMessages", "giữ ổn định");
    }

    @Test
    void resultSchemasDistinguishCollectedErrorsAndValidatedCountFromCommittedData() {
        assertThat(property(schema(InfoResponse.class), "infoMessages").getDescription())
                .contains("checkId", "field=item", "không có dòng nào được lưu riêng");
        assertThat(schema(InvResponse.class).getDescription()).contains("rollback", "error=true");
        assertThat(property(schema(ImportResult.class), "successCount").getDescription())
                .contains("success=false", "không phải số đối tượng đã commit");
        assertThat(property(schema(ImportRequest.class), "type").getEnum()).extracting(Object::toString)
                .contains("GR", "GI", "TRANSFER").doesNotContain("ADJ-IN", "ADJ-OUT");
    }

    @Test
    void createAndImportExposeTypedResponseEnvelopesRatherThanWildcard() throws Exception {
        Method create = InvHeaderController.class.getMethod("createV2", Long.class, String.class, InvRequest.class);
        Method update = InvHeaderController.class.getMethod("updateV2", Long.class, String.class,
                Long.class, InvRequest.class);
        Method validate = InvHeaderController.class.getMethod("validateV2", Long.class, String.class, InvRequest.class);
        Method importData = InvHeaderController.class.getMethod("importData", Long.class, String.class,
                ImportRequest.class);
        for (Method method : new Method[]{create, update, validate, importData}) {
            Type envelope = ((ParameterizedType) method.getGenericReturnType()).getActualTypeArguments()[0];
            assertThat(envelope.getTypeName()).contains("com.xdp.lib.dto.BaseResponse<");
            assertThat(envelope).isInstanceOf(ParameterizedType.class);
            assertThat(method.getAnnotationsByType(ApiResponse.class))
                    .anySatisfy(response -> {
                        assertThat(response.responseCode()).isEqualTo("200");
                        assertThat(response.useReturnTypeSchema()).isTrue();
                    });
            // ModelConverters phải dựng được cả generic envelope, không chỉ nhận diện annotation trên class con.
            assertThat(ModelConverters.getInstance().resolveAsResolvedSchema(
                    new AnnotatedType(envelope).resolveAsRef(false)).schema).isNotNull();
        }
    }

    @Test
    void selectingAuditLotsPublishesTheActualWritePayloadAndCrossLotRule() throws Exception {
        Method method = InvAuditController.class.getMethod("createDetail", Long.class, String.class,
                AuditDetailRequest.class);
        RequestBody body = method.getAnnotation(RequestBody.class);
        assertThat(body.content()[0].schema().implementation()).isEqualTo(AuditDetailRequest.class);
        assertThat(body.content()[0].examples()[0].value()).contains("\"auditId\"", "\"lots\"")
                .doesNotContain("storageScope");
        assertThat(schema(AuditDetailRequest.class).getDescription()).contains("kể cả khác lô", "retry");
        assertThat(property(schema(AuditDetailRequest.class), "lots").getDescription()).contains("vẫn bị chặn");
    }

    private Schema<?> schema(Class<?> type) {
        return ModelConverters.getInstance().resolveAsResolvedSchema(
                new AnnotatedType(type).resolveAsRef(false)).schema;
    }

    private Schema<?> property(Schema<?> schema, String name) {
        assertThat(schema.getProperties()).containsKey(name);
        return schema.getProperties().get(name);
    }
}
