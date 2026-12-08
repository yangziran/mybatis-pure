package cn.kunter.common.tools.security.mybatis.pure;

import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.mybatis.core.MybatisFieldEncryptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure 按实体写入的字段加密钩子，在普通审计处理器之后执行。
 * 填充阶段临时将实体字段加密为 ENC_ 密文供 SQL 使用，
 * 写入完成后由配对的 {@link #afterWrite} 恢复实体为明文，
 * 避免调用方持有的实体残留密文或在加密中途失败时残留半加密状态。
 */
public class PureEncryptAuditFillHandler implements AuditFillHandler {

    private final MybatisFieldEncryptor fieldEncryptor;

    /** 当前线程内待恢复的实体字段原值（按实体身份关联，写入完成后配对清理） */
    private final ThreadLocal<Map<Object, List<Runnable>>> pendingRestores = new ThreadLocal<>();

    public PureEncryptAuditFillHandler(EncryptorManager encryptorManager, EncryptorProperties defaultProperties) {
        this.fieldEncryptor = new MybatisFieldEncryptor(encryptorManager, defaultProperties);
    }

    @Override
    public void fillInsert(Object entity, EntityMetadata metadata) {
        encryptAndStash(entity);
    }

    @Override
    public void fillUpdate(Object entity, EntityMetadata metadata) {
        encryptAndStash(entity);
    }

    @Override
    public void afterWrite(Object entity, EntityMetadata metadata) {
        Map<Object, List<Runnable>> stash = pendingRestores.get();
        if (stash == null) {
            return;
        }
        List<Runnable> restorers = stash.remove(entity);
        if (restorers != null) {
            MybatisFieldEncryptor.restore(restorers);
        }
        if (stash.isEmpty()) {
            pendingRestores.remove();
        }
    }

    private void encryptAndStash(Object entity) {
        List<Runnable> restorers = fieldEncryptor.encrypt(entity);
        if (restorers.isEmpty()) {
            return;
        }
        Map<Object, List<Runnable>> stash = pendingRestores.get();
        if (stash == null) {
            stash = new IdentityHashMap<>();
            pendingRestores.set(stash);
        }
        stash.computeIfAbsent(entity, key -> new ArrayList<>()).addAll(restorers);
    }

}
