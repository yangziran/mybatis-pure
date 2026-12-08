package cn.kunter.mybatis.pure.spring.security;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableId;

/** Boot 集成测试实体。 */
@Table("secure_entity")
public class SecureEntity {

    @TableId
    public Long id;

    public String name;

    @EncryptField
    public String phone;

    public String auditValue;
}
