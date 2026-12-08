package cn.kunter.common.tools.security.mybatis.pure;

import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.mybatis.core.MybatisFieldEncryptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;

/**
 * Pure 按实体写入的字段加密钩子，在普通审计处理器之后执行。
 */
public class PureEncryptAuditFillHandler implements AuditFillHandler {

    private final MybatisFieldEncryptor fieldEncryptor;

    public PureEncryptAuditFillHandler(EncryptorManager encryptorManager, EncryptorProperties defaultProperties) {
        this.fieldEncryptor = new MybatisFieldEncryptor(encryptorManager, defaultProperties);
    }

    @Override
    public void fillInsert(Object entity, EntityMetadata metadata) {
        fieldEncryptor.encrypt(entity);
    }

    @Override
    public void fillUpdate(Object entity, EntityMetadata metadata) {
        fieldEncryptor.encrypt(entity);
    }

}
