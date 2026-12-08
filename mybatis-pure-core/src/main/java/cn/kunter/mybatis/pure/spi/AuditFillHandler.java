package cn.kunter.mybatis.pure.spi;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;

/**
 * 审计字段自动填充扩展点 (SPI) 不在 Core 中依赖任何 Spring 或 Security 框架，由业务系统提供实现。
 */
public interface AuditFillHandler {

    /**
     * 插入时触发
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    void fillInsert(Object entity, EntityMetadata metadata);

    /**
     * 更新时触发（例如 updateById）
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    void fillUpdate(Object entity, EntityMetadata metadata);

    /**
     * 写入执行后的配对回调：与 fillInsert/fillUpdate 一一对应，无论 SQL 执行成功或失败都会触发。
     * 用于恢复填充阶段对实体的临时修改（例如字段加密后的明文还原），
     * 保证写入完成后调用方持有的实体不残留中间状态。
     * @param entity 实体对象
     * @param metadata 实体元数据
     */
    default void afterWrite(Object entity, EntityMetadata metadata) {
    }

}
