package cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto;

import cn.kunter.mybatis.pure.core.BaseMapperPure;
import org.apache.ibatis.annotations.Mapper;

/** 同时满足 BaseMapperPure 与 @Mapper 的接口，验证不会重复注册。 */
@Mapper
public interface AnnotatedPureMapper extends BaseMapperPure<PureScanEntity> {
}
