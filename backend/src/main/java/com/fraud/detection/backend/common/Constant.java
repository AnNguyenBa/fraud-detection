package com.fraud.detection.backend.common;

public final class Constant {

    private Constant() {
    }

    public static final String TXN_SOURCE_REALTIME = "REALTIME";
    public static final String TXN_SOURCE_CSV = "CSV";
    public static final String TXN_SOURCE_ORACLE = "ORACLE";

    public static final String TXN_STATUS_PENDING = "CHO_CHAM";
    public static final String TXN_STATUS_SCORED = "DA_CHAM";
    public static final String TXN_STATUS_ERROR = "LOI_CHAM";

    public static final String RISK_LOW = "THAP";
    public static final String RISK_MEDIUM = "TRUNG_BINH";
    public static final String RISK_HIGH = "CAO";

    public static final String PREDICTION_FRAUD = "FRAUD";
    public static final String PREDICTION_NORMAL = "NORMAL";

    public static final String ALERT_STATUS_NEW = "MOI";
    public static final String ALERT_STATUS_REVIEWING = "DANG_XEM";
    public static final String ALERT_STATUS_CLOSED = "DA_DONG";

    public static final String VERDICT_FRAUD = "GIAN_LAN";
    public static final String VERDICT_NORMAL = "BINH_THUONG";
    public static final String VERDICT_NEED_MORE_INFO = "CAN_XEM_THEM";

    public static final String ROLE_MANAGER = "QUAN_LY";
    public static final String ROLE_STAFF = "NHAN_VIEN";
}
