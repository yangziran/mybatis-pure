package cn.kunter.mybatis.pure.spring.spi;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 Spring 容器的审计字段填充处理器实现
 */
public class SpringAuditFillHandler implements AuditFillHandler {

    /**
     * 填充插入时的审计字段
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    @Override
    public void fillInsert(Object entity, EntityMetadata metadata) {
        fill(entity, metadata, true);
    }

    /**
     * 填充更新时的审计字段
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    @Override
    public void fillUpdate(Object entity, EntityMetadata metadata) {
        fill(entity, metadata, false);
    }

    /**
     * 按 Spring 顺序填充；桥接内部失败时，立即逆序清理本次已完成的处理器
     */
    private void fill(Object entity, EntityMetadata metadata, boolean insert) {
        List<AuditFillHandler> springBeans = MybatisPureContextBridge.getBeans(AuditFillHandler.class);
        List<AuditFillHandler> completed = new ArrayList<>();
        try {
            for (AuditFillHandler springBean : springBeans) {
                if (springBean != this) {
                    if (insert) {
                        springBean.fillInsert(entity, metadata);
                    } else {
                        springBean.fillUpdate(entity, metadata);
                    }
                    completed.add(springBean);
                }
            }
        } catch (RuntimeException | Error failure) {
            for (int i = completed.size() - 1; i >= 0; i--) {
                try {
                    completed.get(i).afterWrite(entity, metadata);
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        }
    }

    /**
     * 写入执行后的配对回调：按填充的相反顺序转发给容器中全部审计处理器，
     * 保证任一清理回调失败时其余处理器仍能恢复临时修改
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    @Override
    public void afterWrite(Object entity, EntityMetadata metadata) {
        List<AuditFillHandler> springBeans = MybatisPureContextBridge.getBeans(AuditFillHandler.class);
        Throwable failure = null;
        for (int i = springBeans.size() - 1; i >= 0; i--) {
            AuditFillHandler springBean = springBeans.get(i);
            if (springBean != this) {
                try {
                    springBean.afterWrite(entity, metadata);
                } catch (RuntimeException | Error e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
        }
        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

}
