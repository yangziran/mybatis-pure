package cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto;

import cn.kunter.mybatis.pure.core.BaseMapperPure;

/** 未标注 @Mapper 的 Pure Mapper，验证按 BaseMapperPure 标记自动扫描。 */
public interface PlainPureMapper extends BaseMapperPure<PureScanEntity> {
}
