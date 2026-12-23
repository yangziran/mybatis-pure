package cn.kunter.mybatis.pure.spring.autoconfigure;

import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.AnnotatedPureMapper;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.OrdinaryInterface;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.PlainMapper;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.PlainPureMapper;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto.PureScanEntity;
import cn.kunter.mybatis.pure.spring.autoconfigure.fixture.manual.ManualOnlyMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** MyBatis-Pure 自动扫描 Mapper 集成测试。 */
class MybatisPureMapperAutoConfigurationTests {

    @Test
    void autoScansPureAndMapperInterfacesWithoutMapperOrMapperScanAnnotation() {
        try (ConfigurableApplicationContext context = start(AutoScanApplication.class, "pure_auto_scan")) {
            assertNotNull(context.getBean(PlainPureMapper.class));
            assertNotNull(context.getBean(AnnotatedPureMapper.class));
            assertNotNull(context.getBean(PlainMapper.class));
            assertTrue(context.getBeansOfType(OrdinaryInterface.class).isEmpty());
            assertTrue(context.getBeansOfType(ManualOnlyMapper.class).isEmpty());

            SqlSessionFactory factory = context.getBean(SqlSessionFactory.class);
            assertTrue(factory.getConfiguration().getMapperRegistry().hasMapper(PlainPureMapper.class));
            assertTrue(factory.getConfiguration().getMapperRegistry().hasMapper(AnnotatedPureMapper.class));
            assertTrue(factory.getConfiguration().getMapperRegistry().hasMapper(PlainMapper.class));
            assertFalse(factory.getConfiguration().getMapperRegistry().hasMapper(OrdinaryInterface.class));

            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            jdbc.execute("create table pure_auto_scan_entity (id bigint primary key, name varchar(64))");

            PureScanEntity entity = new PureScanEntity();
            entity.id = 1L;
            entity.name = "auto";
            PlainPureMapper plainMapper = context.getBean(PlainPureMapper.class);
            assertEquals(1, plainMapper.insert(entity));
            assertEquals("auto", plainMapper.selectById(1L).orElseThrow().name);
            assertEquals("auto", context.getBean(AnnotatedPureMapper.class).selectById(1L).orElseThrow().name);
        }
    }

    @Test
    void manualMapperScanBacksOffPureAutoScanner() {
        try (ConfigurableApplicationContext context = start(ManualScanApplication.class, "pure_manual_scan")) {
            assertNotNull(context.getBean(ManualOnlyMapper.class));
            assertTrue(context.getBeansOfType(PlainPureMapper.class).isEmpty());
            assertTrue(context.getBeansOfType(PlainMapper.class).isEmpty());

            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            jdbc.execute("create table pure_auto_scan_entity (id bigint primary key, name varchar(64))");
            PureScanEntity entity = new PureScanEntity();
            entity.id = 2L;
            entity.name = "manual";
            ManualOnlyMapper manualMapper = context.getBean(ManualOnlyMapper.class);
            assertEquals(1, manualMapper.insert(entity));
            assertEquals("manual", manualMapper.selectById(2L).orElseThrow().name);
        }
    }

    @Test
    void autoConfigurationOrdersBeforeMybatisAndMybatisPlusScanners() {
        AutoConfiguration autoConfiguration = MybatisPureAutoConfiguration.class.getAnnotation(AutoConfiguration.class);
        assertNotNull(autoConfiguration);
        assertTrue(List.of(autoConfiguration.beforeName()).containsAll(List.of(
                "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration",
                "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")),
                "Pure 扫描器必须排在 MyBatis 官方与 MP 默认扫描器之前，否则无 @Mapper 的 Pure 接口会在共存时漏扫");
        assertEquals(0, autoConfiguration.afterName().length, "禁止改回 afterName 退让给仅识别 @Mapper 的扫描器");
    }

    private ConfigurableApplicationContext start(Class<?> applicationClass, String database) {
        return new SpringApplicationBuilder(applicationClass)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.main.banner-mode=off",
                        "spring.datasource.url=jdbc:h2:mem:" + database + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "spring.datasource.username=sa",
                        "spring.datasource.password=",
                        "spring.datasource.driver-class-name=org.h2.Driver",
                        "mybatis.configuration.map-underscore-to-camel-case=true")
                .run();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @AutoConfigurationPackage(basePackages = "cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto")
    static class AutoScanApplication {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @MapperScan("cn.kunter.mybatis.pure.spring.autoconfigure.fixture.manual")
    static class ManualScanApplication {
    }
}
