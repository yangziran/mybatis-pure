package cn.kunter.mybatis.pure.spring.autoconfigure;

import cn.kunter.mybatis.pure.core.BaseMapperPure;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.mybatis.spring.mapper.MapperScannerConfigurer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Mybatis Pure 自动配置类。
 * 在未显式声明 {@code @MapperScan}、{@code MapperScannerConfigurer} 或 {@code MapperFactoryBean} 时，
 * 按 Spring Boot 自动配置包自动扫描继承 {@link BaseMapperPure} 或标注 {@code @Mapper} 的接口。
 * 本扫描器是 MyBatis 官方与 MyBatis-Plus 默认扫描器的功能超集，故排在二者之前统一接管扫描，
 * 避免它们的扫描器（仅识别 {@code @Mapper}）先注册后导致无 {@code @Mapper} 的 Pure 接口漏扫。
 */
@AutoConfiguration(beforeName = {"org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration",
        "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration"})
@ConditionalOnClass({ BaseMapperPure.class, MapperScannerConfigurer.class, SqlSessionFactory.class })
public class MybatisPureAutoConfiguration {

    /**
     * 兜底自动扫描配置，存在显式 Mapper 扫描或手动注册 Mapper 时退让
     */
    @Configuration(proxyBeanMethods = false)
    @Import(PureMapperScannerRegistrar.class)
    @ConditionalOnMissingBean({ MapperFactoryBean.class, MapperScannerConfigurer.class })
    public static class MapperScannerNotFoundConfiguration {
    }

}
