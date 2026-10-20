package com.educycle.governance.domain;

/** 申诉复核结果（06 §1）。 */
public enum AppealResult {
    /** 维持处罚 */
    UPHOLDED,
    /** 减轻处罚 */
    REDUCED,
    /** 撤销处罚 */
    REVERSED
}
