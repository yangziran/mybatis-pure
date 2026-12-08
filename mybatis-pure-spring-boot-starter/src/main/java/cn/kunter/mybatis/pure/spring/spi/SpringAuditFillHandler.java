package cn.kunter.mybatis.pure.spring.spi;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;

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
        List<AuditFillHandler> springBeans = MybatisPureContextBridge.getBeans(AuditFillHandler.class);
        for (AuditFillHandler springBean : springBeans) {
            if (springBean != this) {
                springBean.fillInsert(entity, metadata);
            }
        }
    }

    /**
     * 填充更新时的审计字段
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    @Override
    public void fillUpdate(Object entity, EntityMetadata metadata) {
        List<AuditFillHandler> springBeans = MybatisPureContextBridge.getBeans(AuditFillHandler.class);
        for (AuditFillHandler springBean : springBeans) {
            if (springBean != this) {
                springBean.fillUpdate(entity, metadata);
            }
        }
    }

    /**
     * 写入执行后的配对回调：按同一顺序转发给容器中全部审计处理器，
     * 保证填充阶段的临时修改（如字段加密）能够被对应处理器恢复
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    @Override
    public void afterWrite(Object entity, EntityMetadata metadata) {
        List<AuditFillHandler> springBeans = MybatisPureContextBridge.getBeans(AuditFillHandler.class);
        for (AuditFillHandler springBean : springBeans) {
            if (springBean != this) {
                springBean.afterWrite(entity, metadata);
            }
        }
    }

}
