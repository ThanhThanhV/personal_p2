package com.xdp.inv.wms.operation.model;

import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WmsDocumentCodeTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");

    @Test
    void normalizesManualRequestAndTaskCodes() {
        String code = " req-gi_01.a ";

        assertEquals("REQ-GI_01.A", WmsRequestHeader.of(CONTEXT,
                WmsRequestHeaderDTO.builder().code(code).type("REQ-GI").build()).getCode());
        assertEquals("REQ-GI_01.A", WmsRequestHeader.of(CONTEXT, code, "REQ-GI").getCode());
        assertEquals("REQ-GI_01.A", WmsTask.of(CONTEXT,
                WmsTaskDTO.builder().code(code).taskType("PICKING").build()).getCode());
        assertEquals("REQ-GI_01.A", WmsTask.of(CONTEXT, code,
                ApplicationConstants.WmsTaskType.PICKING).getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REQ GI", "REQ\tGI", "REQ\nGI", "YÊU-CẦU", "REQ@01", "REQ/01", "REQ#01",
            "REQ\u00a0GI", "REQ-GI-12345678901234567890123456789012345678901234567890"})
    void rejectsInvalidManualAndGeneratedCodes(String code) {
        assertThrows(BusinessException.class, () -> WmsRequestHeader.of(CONTEXT,
                WmsRequestHeaderDTO.builder().code(code).type("REQ-GI").build()));
        assertThrows(BusinessException.class, () -> WmsRequestHeader.of(CONTEXT, code, "REQ-GI"));
        assertThrows(BusinessException.class, () -> WmsTask.of(CONTEXT,
                WmsTaskDTO.builder().code(code).taskType("PICKING").build()));
        assertThrows(BusinessException.class, () -> WmsTask.of(CONTEXT, code,
                ApplicationConstants.WmsTaskType.PICKING));
    }

    @Test
    void keepsAutomaticTaskCodesWhenCodeIsOmitted() {
        assertTrue(WmsTask.of(CONTEXT, WmsTaskDTO.builder().taskType("PICKING").build())
                .getCode().matches("TSK-PICKING-[0-9]+"));
    }

    @ParameterizedTest
    @EnumSource(ApplicationConstants.WmsTaskType.class)
    void generatedTaskCodesKeepNormalSourcesAndHandleLegacyOrLongSources(
            ApplicationConstants.WmsTaskType taskType
    ) {
        assertEquals(taskType.getPrefix() + "SOURCE-001",
                WmsTask.generateCodeFromSource(taskType, "source-001", 137L, false));

        for (String sourceCode : new String[]{"ycnk chien", "GR/001", "YÊU-CẦU", "A".repeat(50), null}) {
            String code = WmsTask.generateCodeFromSource(taskType, sourceCode, 137L, false);
            assertEquals(taskType.getPrefix() + "137", code);
            WmsDocumentCodeValidator.validateStored(code);
        }
    }

    @ParameterizedTest
    @EnumSource(ApplicationConstants.WmsTaskType.class)
    void regeneratedTaskCodesAreUniqueAndFitMaximumLength(
            ApplicationConstants.WmsTaskType taskType
    ) {
        String sourceCode = "A".repeat(50 - taskType.getPrefix().length());
        String first = WmsTask.generateCodeFromSource(taskType, sourceCode, 137L, true);
        String second = WmsTask.generateCodeFromSource(taskType, sourceCode, 137L, true);

        assertEquals(50, first.length());
        assertFalse(first.equals(second));
        assertTrue(first.matches(taskType.getPrefix() + "A+-R[0-9]+"));
        WmsDocumentCodeValidator.validateStored(first);
        WmsDocumentCodeValidator.validateStored(second);
    }

    @Test
    void allowsMaximumLengthAndEquivalentUpdateButRejectsRenaming() {
        String code = "A".repeat(50);
        assertEquals(code, WmsRequestHeader.of(CONTEXT, code, "REQ-GI").getCode());
        WmsDocumentCodeValidator.validateUnchanged("REQ-GI-001", " req-gi-001 ");
        assertThrows(BusinessException.class,
                () -> WmsDocumentCodeValidator.validateUnchanged("REQ-GI-001", "REQ-GI-002"));
    }

    @Test
    void commonCodeFormatErrorKeepsItsNumericCodeAndSuppliesTheLengthLimit() {
        assertEquals("common.validate.invalid.code.format",
                ApplicationConstants.ValidationCode.invalid_code_format.getMsg());
        BusinessException tooLong = assertThrows(BusinessException.class,
                () -> WmsDocumentCodeValidator.normalize("A".repeat(51)));
        BusinessException notNormalized = assertThrows(BusinessException.class,
                () -> WmsDocumentCodeValidator.validateStored("req-gi-001"));

        for (BusinessException error : new BusinessException[]{tooLong, notNormalized}) {
            assertEquals("11460", error.getCode());
            assertArrayEquals(new Object[]{50}, error.getArgs());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"message.properties", "message_vi.properties", "message_lo.properties"})
    void commonCodeFormatMessageSupportsDifferentLengthLimits(String file) throws Exception {
        Properties messages = new Properties();
        try (var stream = WmsDocumentCodeTest.class.getResourceAsStream("/language/" + file)) {
            assertNotNull(stream);
            messages.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }

        String template = messages.getProperty("common.validate.invalid.code.format");
        assertNotNull(template);
        assertFalse(template.isBlank());
        assertFalse(messages.containsKey("wms_document.validate.invalid.code"));
        for (int maxLength : new int[]{50, 120}) {
            String formatted = new MessageFormat(template, Locale.ROOT)
                    .format(new Object[]{maxLength});
            assertTrue(formatted.contains(String.valueOf(maxLength)));
            assertFalse(formatted.contains("{0}"));
            assertFalse(formatted.contains("WMS"));
        }
    }
}
