package cn.kunter.mybatis.pure.spring.autoconfigure.fixture.manual;

import cn.kunter.mybatis.pure.core.BaseMapperPure;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.PureScanEntity;

/** 位于独立包中的 Pure Mapper，用于验证显式 @MapperScan 退让语义。 */
public interface ManualOnlyMapper extends BaseMapperPure<PureScanEntity> {
}
