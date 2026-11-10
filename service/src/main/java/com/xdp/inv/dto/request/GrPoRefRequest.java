package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@Schema(description = "Bo loc tham chieu GR-PO tai kho. Body {} hop le voi /refs; /lines can grCode.")
public class GrPoRefRequest {

    @Size(max = 100)
    @Schema(description = "Ma phieu KHO dang sua, khong phai ma GR nguon. Null/rong/# la tao moi. "
            + "Phieu PO day chi thay GR goc; ma kho khong ton tai tra loi, khong mo rong scope.",
            example = "INV-001", maxLength = 100)
    private String receiptCode;

    @Size(max = 100)
    @Schema(description = "Ma GR ben PO, bat buoc khi goi /lines. /refs khong dung truong nay. "
            + "Voi phieu PO day, ma nay phai trung GR goc.", example = "GR-001", maxLength = 100)
    private String grCode;

    @Size(max = 200)
    @Schema(description = "Tim theo ma GR khi goi /refs. Null/rong/# la khong loc tu khoa. "
            + "Khong mo rong scope cua phieu PO day; /lines khong dung truong nay.",
            example = "GR-", maxLength = 200)
    private String keyword;

    @Schema(description = "ID site de loc dong GR. Null hoac -1 la tat ca site; "
            + "khong mo rong scope GR goc.", example = "30")
    private Long siteId;

    @Size(max = 100)
    @Schema(description = "Ma nha cung cap de loc GR tham chieu khi header da chon NCC", example = "NCC-00013", maxLength = 100)
    private String vendorCode;
}
