package com.educycle.infrastructure.file;

/**
 * 文件读取权限规则：各业务模块按绑定的 business_type 注册实现，
 * 判定该业务对象的参与者能否读取文件（01 §2.1 权限规则）。
 */
public interface FileAccessRule {

    /** 绑定的业务类型，如 verification_proof / item_image / chat_image。 */
    String businessType();

    /** 用户是否能读取指定文件（通过该业务类型绑定）。 */
    boolean canRead(long fileId, long userId);
}
