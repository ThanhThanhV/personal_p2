package com.xdp.inv.mcp.constant;

/**
 * Hợp đồng discovery của MCP: tên tool ổn định, mô tả 3W và mô tả tham số dùng tại annotation.
 * Các giá trị annotation phải là hằng số compile-time; lời nhắn cho khách vẫn dùng bundle i18n.
 */
public final class InvToolConstants {
    private InvToolConstants() {
    }

    /**
     * Tên tool gốc; không đổi khi chỉ đổi tên class Java hoặc tái cấu trúc package.
     */
    public static final class Names {
        public static final String GET_QUERY_CONTEXT = "inv_get_query_context";
        public static final String FIND_ITEMS = "inv_find_items";
        public static final String FIND_STORAGE = "inv_find_storage";
        public static final String FIND_LOCATIONS = "inv_find_locations";
        public static final String SEARCH_GR_RECEIPTS = "inv_search_gr_receipts";
        public static final String SEARCH_DOCUMENTS = "inv_search_documents";
        public static final String GET_DOCUMENT_DETAIL = "inv_get_document_detail";
        public static final String GET_ITEM_MOVEMENTS = "inv_get_item_movements";
        public static final String GET_STOCK_ALERTS = "inv_get_stock_alerts";
        public static final String GET_STOCK = "inv_get_stock";
        public static final String FIND_LOTS = "inv_find_lots";
        public static final String FIND_SERIALS = "inv_find_serials";

        private Names() {
        }
    }

    /**
     * Mô tả WHEN/WHERE/WHO cho agent; cập nhật đồng thời runtime guide nếu đổi cách sử dụng.
     */
    public static final class Descriptions {
        public static final String LINK_GUIDANCE = """
                Có mfeLink: dùng nguyên chuỗi trong Markdown [mã phiếu](mfeLink) để mở modal MFE.
                Link null/rỗng thì chỉ trả mã text, không tự ghép ID/URL/registryKey hoặc coi link là quyền đọc.
                """;
        public static final String APPROVAL_GUIDANCE = """
                Phiếu chờ duyệt: statuses=[2], workScope=VISIBLE; phiếu tôi tạo chờ duyệt: [2], MY_REQUESTS.
                Chờ đến lượt tôi xử lý: MY_PENDING; đã xử lý: MY_PROCESSED, không đồng nghĩa phiếu đã duyệt.
                Đếm bằng totalElements của cùng bộ lọc, không suy từ trang hoặc task pending khác phạm vi.
                Hỏi tiếp giữ site/kho/kỳ/status/workScope, thay bộ lọc về page=0. Không suy quyền bấm duyệt.
                """;
        public static final String FIND_LOCATIONS = """
                WHEN: cần tìm mã/tên khu vực, dãy/kệ/ô vị trí trước khi lọc tồn theo locationCodes.
                WHERE: danh mục vị trí MD trong site/kho đã chọn, có paging; không phải số tồn vật lý WMS.
                WHO: user/company xác thực và quyền đọc tổng hợp site. Nhiều kết quả phải hỏi chọn mã.
                Không đổi site/kho để tìm hộ; danh mục vị trí không chứng minh hàng đang nằm tại đó.
                """;
        public static final String SEARCH_GR_RECEIPTS = """
                WHEN: đã biết mã GR chính xác bên PO, hỏi GR đó đã phát sinh những phiếu Kho nào.
                WHERE: tham chiếu refHeaderCode trên dòng GR-PO tại Kho, không đoán theo tiền tố mã;
                totalElements là số phiếu Kho trong scope, không phải số lần còn được kéo hoặc lượng còn lại.
                WHO: user/company xác thực, mọi site nguồn/đích của phiếu phải thuộc siteCodes đã kiểm quyền;
                lọc quyền trước COUNT/paging. Trang rỗng không chứng minh GR không tồn tại hoặc chưa nhập.
                Không đọc header/giá GR tại PO; số dư và nguồn kéo dùng tool PO đã cấp quyền riêng.
                """;
        public static final String GET_QUERY_CONTEXT = """
                WHEN: bắt đầu hỏi về Kho, chưa rõ site hoặc cần mốc giờ/múi giờ để hiểu hôm qua, tháng trước.
                WHERE: danh sách site được phép đọc tổng hợp của Kho, có phân trang.
                WHO: user/company từ assertion đã xác thực. READ_ONLY theo owner không đủ quyền tra tổng tồn.
                Chọn site từ kết quả này trước khi tra số liệu; không nhận companyId/uid do LLM tự khai.
                """;
        public static final String FIND_ITEMS = """
                WHEN: chưa rõ mã hàng, tên không dấu hoặc gõ sai; tìm mã chính xác trước rồi gợi ý MD có giới hạn.
                WHERE: danh mục hàng của công ty hiện tại, gồm cả hàng không có tồn; không dùng suggest chỉ lấy hàng
                còn tồn.
                WHO: user/company đã xác thực; chỉ trả mã, tên và đơn vị, không trả giá vốn hoặc tài khoản.
                selectionRequired=true: hỏi khách xác nhận mã, không tự lấy gợi ý đầu tiên. NO_CANDIDATE không có
                nghĩa tồn bằng 0.
                candidatePoolLimited=true: tập gợi ý chưa đầy đủ; thử từ khóa khác, không quét toàn bộ danh mục.
                """;
        public static final String FIND_STORAGE = """
                WHEN: chưa rõ kho, cần tìm mã kho theo tên; xác định site trước bằng inv_get_query_context.
                WHERE: kho thuộc các site đã chọn, danh mục MD có phân trang; không phải tồn vật lý WMS.
                WHO: kiểm lại quyền đọc tổng hợp site của user mỗi lượt; nhiều kho cùng tên phải hỏi khách chọn.
                matchMode=SUGGESTION là gợi ý từ một trang trong cùng site, không phải kết quả khớp từ khóa.
                Xác nhận mã kho trước khi tra tồn; candidatePoolLimited=true nghĩa là chưa xem đủ tập ứng viên.
                """;
        public static final String SEARCH_DOCUMENTS = """
                WHEN: tìm phiếu theo mã/số chứng từ hoặc khoảng NGÀY CHỨNG TỪ from/to ISO-8601 inclusive.
                Không có keyword thì bắt buộc kỳ tối đa 366 ngày. onlyCreatedByMe chỉ lọc NGƯỜI TẠO, không phải
                người duyệt.
                WHERE: phiếu có dòng trong site/kho đã chọn; tái sử dụng search và phân trang hiện hữu của Kho.
                WHO: user/company đã xác thực, quyền site đọc tổng hợp và quyền danh sách chứng từ hiện hữu.
                statuses: 1=đã duyệt, 2=chờ duyệt, 3=từ chối, 4=đã hủy, 5=mới, 6=mở lại theo hệ thống.
                Chỉ trả tóm tắt, không giá/thành tiền. Đã duyệt không tự có nghĩa đã ghi sổ trong luồng WMS.
                """ + APPROVAL_GUIDANCE + LINK_GUIDANCE;
        public static final String GET_DOCUMENT_DETAIL = """
                WHEN: đã biết MÃ PHIẾU chính xác, cần đọc đầu phiếu và trang dòng hàng.
                WHERE: InvHeader/InvTransaction; siteCodes phải bao gồm TOÀN BỘ site nguồn và đích của phiếu.
                WHO: cần quyền đọc tổng hợp mọi site trên phiếu; không chỉ kiểm dòng đầu hoặc trang đang đọc.
                Không trả entity, data nội bộ hoặc giá vốn. Lượng chứng từ không phải số tồn và không chứng minh đã
                ghi sổ.
                execution.postingState dựa marker: POSTED/AWAITING_EXECUTION/CANCELLED_BEFORE_POSTING/NOT_CONFIRMED.
                NOT_CONFIRMED không phải chưa ghi sổ. reference chỉ là tham chiếu lưu tại Kho, không cấp quyền PO.
                """ + LINK_GUIDANCE;
        public static final String GET_ITEM_MOVEMENTS = """
                WHEN: hỏi lịch sử nhập/xuất của hàng đã xác định; hai mốc ISO-8601 có offset, tối đa 366 ngày.
                from/to đều inclusive theo report-v2/item-history, khác stockBefore exclusive.
                WHERE: giao dịch theo site/kho đã chọn, không phải số tồn; dấu nhập/xuất theo báo cáo hiện hữu.
                WHO: user/company đã xác thực và quyền đọc tổng hợp các site; không trả giá vốn/thành tiền.
                Trả phân trang; không tính tổng toàn bộ từ một trang hoặc cộng khác đơn vị.
                """;
        public static final String GET_STOCK_ALERTS = """
                WHEN: hỏi hàng dưới Min/vượt Max tại CUỐI NGÀY yyyy-MM-dd theo Asia/Ho_Chi_Minh, cần checkpoint báo
                cáo.
                WHERE: tổng hợp trên đúng các site/kho đã chọn theo report-v2/inventory-alert, không phải cảnh báo
                từng kho.
                WHO: user/company đã xác thực và quyền đọc tổng hợp site; không trả giá trị tồn hoặc giá vốn.
                Thiếu checkpoint là lỗi, không có nghĩa không có cảnh báo. Không cộng lượng khác đơn vị hoặc dự báo
                tương lai.
                """;
        public static final String GET_STOCK = """
                WHEN: hỏi tồn, giữ hoặc khả dụng của mã hàng đã xác định; không có stockBefore thì lấy tồn hiện tại.
                Có stockBefore: onHand là tồn lũy kế TRƯỚC mốc ISO-8601 có offset, exclusive; không phải phát sinh
                trong kỳ.
                allocated/allocatedSo/Do/Gi luôn là giữ hiện tại. available=onHand-allocated, không gọi là khả dụng
                lịch sử.
                WHERE: tồn chính thức item_warehouse theo site/kho/vị trí; không cộng tồn vật lý WMS item_location.
                WHO: user/company đã xác thực và quyền site admin hoặc member READ_GROUP; kiểm quyền trước query.
                Trang rỗng không chứng minh tồn bằng 0. Không cộng khác đơn vị hoặc suy tổng toàn bộ từ một trang.
                """;
        public static final String FIND_LOTS = """
                WHEN: tra lô/HSD của hàng đã xác định; expiredAfter exclusive, expiredOnOrBefore inclusive, ISO-8601
                có offset.
                SẮP hết hạn: dùng expiredAfter=queriedAt từ context và mốc cuối tương lai để không lẫn lô ĐÃ hết
                hạn.
                remainingOnly mặc định true chỉ lấy lô còn số dư; expiredAt null không có nghĩa đã hết hạn.
                WHERE: lot_master chính thức theo site/kho, phân trang tại DB; không phải vị trí vật lý Picking.
                WHO: user/company đã xác thực và quyền đọc tổng hợp site; không trả giá vốn.
                remainingQuantity là số dư lô, không phải khả dụng sau giữ SO/DO/GI; không cộng thêm vào tồn Kho.
                """;
        public static final String FIND_SERIALS = """
                WHEN: tìm serial/serial nhà cung cấp, cần biết trạng thái và vị trí tồn HIỆN TẠI.
                WHERE: serial query hiện hữu, giới hạn theo site/kho hiện tại; không trả lịch sử của kho khác.
                WHO: user/company đã xác thực và quyền đọc tổng hợp site; có phân trang.
                Không thay số serial bằng số lượng hàng và không suy trạng thái ngoài lifecycleStatus được trả về.
                """;

        private Descriptions() {
        }
    }

    /**
     * Mô tả thống nhất cho tham số; giới hạn thực tế được kiểm tra bằng InvToolInputUtils.
     */
    public static final class Parameters {
        public static final String WORK_SCOPE =
                "VISIBLE mặc định; MY_REQUESTS do tôi tạo; MY_PENDING chờ tôi xử lý; MY_PROCESSED đã xử lý.";
        public static final String GR_CODE = "Mã GR chính xác bên PO đã được người dùng xác nhận.";
        public static final String SITE_CODES =
                "Mã site đã xác định, tối đa 20 mã; phải thuộc phạm vi được phép đọc tổng "
                        + "hợp.";
        public static final String ITEM_CODES = "Mã hàng chính xác đã xác nhận, tối đa 20 mã.";
        public static final String WAREHOUSE_CODES =
                "Mã kho thuộc các site đã chọn; để trống để tra trong toàn bộ các site đó.";
        public static final String LOCATION_CODES = "Mã vị trí tồn chính thức thuộc site/kho đã chọn, tối đa 20 mã.";
        public static final String PAGE = "Trang bắt đầu từ 0; mặc định 0.";
        public static final String SIZE = "Số dòng mỗi trang, mặc định 20, tối đa 50.";
        public static final String LIMIT = "Số ứng viên trả về, mặc định 20, tối đa 50.";
        public static final String ITEM_KEYWORD =
                "Mã hoặc từ khóa hàng hóa, tối đa 160 ký tự; chưa rõ mã thì cần xác nhận gợi "
                        + "ý.";
        public static final String STORAGE_KEYWORD = "Từ khóa tên hoặc mã kho trong các site đã chọn.";
        public static final String DOCUMENT_KEYWORD = "Từ khóa mã phiếu hoặc số chứng từ, tối đa 160 ký tự.";
        public static final String SERIAL_KEYWORD = "Từ khóa mã serial hoặc serial nhà cung cấp, tối đa 160 ký tự.";
        public static final String TRANSACTION = "Mã nhóm nghiệp vụ theo hệ thống, ví dụ GR, GI hoặc TRANSFER.";
        public static final String STATUSES =
                "Mã trạng thái workflow: 1/2/3/4/5/6; để trống theo quy tắc search hiện hữu.";
        public static final String DOCUMENT_FROM = "Ngày chứng từ bắt đầu, ISO-8601 có offset, bao gồm mốc này.";
        public static final String DOCUMENT_TO = "Ngày chứng từ kết thúc, ISO-8601 có offset, bao gồm mốc này.";
        public static final String MOVEMENT_FROM = "Thời điểm giao dịch bắt đầu, ISO-8601 có offset, bao gồm mốc này.";
        public static final String MOVEMENT_TO = "Thời điểm giao dịch kết thúc, ISO-8601 có offset, bao gồm mốc này.";
        public static final String ONLY_CREATED_BY_ME =
                "true chỉ lấy phiếu do tôi tạo; không có nghĩa là công việc tôi phải duyệt.";
        public static final String DOCUMENT_CODE = "Mã phiếu chính xác đã xác định.";
        public static final String STOCK_BEFORE =
                "Tồn trước mốc ISO-8601 có offset, exclusive; để trống lấy tồn hiện tại.";
        public static final String END_OF_DAY =
                "Ngày chốt tồn yyyy-MM-dd, bao gồm toàn bộ ngày theo múi giờ nghiệp vụ.";
        public static final String EXPIRED_AFTER =
                "HSD sau mốc ISO-8601 có offset, exclusive; sắp hết hạn dùng queriedAt làm "
                        + "mốc đầu.";
        public static final String EXPIRED_ON_OR_BEFORE = "HSD đến mốc ISO-8601 có offset, bao gồm mốc này.";
        public static final String REMAINING_ONLY = "Chỉ lấy lô còn số dư; mặc định true.";

        private Parameters() {
        }
    }

}
