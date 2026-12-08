package cn.kunter.mybatis.pure.spring.security;

import cn.kunter.common.tools.security.constant.SecurityConstants;
import cn.kunter.common.tools.security.core.EncryptContext;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.mybatis.interceptor.MybatisDecryptInterceptor;
import cn.kunter.common.tools.security.mybatis.interceptor.MybatisEncryptInterceptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.common.tools.security.mybatis.pure.PureEncryptAuditFillHandler;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.sql.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Boot 4、MyBatis Starter 与 Pure Security 的 H2 集成测试。 */
class BootSecurityIntegrationTests {

    private static final String TEST_PACKAGE = "cn.kunter.mybatis.pure.spring.security";

    private static SecureEntity entity(long id, String name, String phone) {
        SecureEntity entity = new SecureEntity();
        entity.id = id;
        entity.name = name;
        entity.phone = phone;
        return entity;
    }

    private static void createTable(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("create table secure_entity (" +
                    "id bigint primary key, " +
                    "name varchar(100) default 'DEFAULT_NAME', " +
                    "phone varchar(512), " +
                    "audit_value varchar(100))");
        }
    }

    private static RawRow rawRow(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select name, phone, audit_value from secure_entity where id=?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return new RawRow(result.getString("name"), result.getString("phone"),
                        result.getString("audit_value"));
            }
        }
    }

    @Test
    void autoConfigurationResources_loadAndSecurityIsDisabledByDefault() {
        try (ConfigurableApplicationContext context = start(DisabledApplication.class, "pure_security_disabled",
                false)) {
            assertSame(context, MybatisPureContextBridge.getApplicationContext());
            assertTrue(context.getBeansOfType(EncryptorManager.class).isEmpty());
            assertTrue(context.getBeansOfType(MybatisEncryptInterceptor.class).isEmpty());
            assertTrue(context.getBeansOfType(MybatisDecryptInterceptor.class).isEmpty());
            assertTrue(context.getBeansOfType(PureEncryptAuditFillHandler.class).isEmpty());

            SqlSessionFactory factory = context.getBean(SqlSessionFactory.class);
            assertTrue(factory.getConfiguration().getInterceptors().stream()
                    .noneMatch(item -> item instanceof MybatisEncryptInterceptor || item instanceof MybatisDecryptInterceptor));
        }
    }

    @Test
    void enabledSecurity_encryptsPureWritesDecryptsResultsAndRunsHandlersOnce() throws SQLException {
        try (ConfigurableApplicationContext context = start(EnabledApplication.class, "pure_security_enabled", true)) {
            assertSame(context, MybatisPureContextBridge.getApplicationContext());
            MybatisEncryptInterceptor encryptInterceptor = context.getBean(MybatisEncryptInterceptor.class);
            MybatisDecryptInterceptor decryptInterceptor = context.getBean(MybatisDecryptInterceptor.class);
            CountingPureEncryptAuditFillHandler pureEncryptHandler =
                    context.getBean(CountingPureEncryptAuditFillHandler.class);
            assertNotNull(context.getBean(SecureEntityMapper.class));

            SqlSessionFactory factory = context.getBean(SqlSessionFactory.class);
            assertTrue(factory.getConfiguration().getInterceptors().contains(encryptInterceptor));
            assertTrue(factory.getConfiguration().getInterceptors().contains(decryptInterceptor));
            assertEquals(SecureEntity.class,
                    factory.getConfiguration().getTypeAliasRegistry().getTypeAliases().get("secureentity"));

            CountingEncryptorManager encryptorManager = context.getBean(CountingEncryptorManager.class);
            CountingAuditHandler auditHandler = context.getBean(CountingAuditHandler.class);
            try (SqlSession session = factory.openSession(true)) {
                createTable(session.getConnection());
                SecureEntityMapper mapper = session.getMapper(SecureEntityMapper.class);

                SecureEntity inserted = entity(1L, "initial", "13800000000");
                assertEquals(1, mapper.insert(inserted));
                assertEquals(1, auditHandler.insertCalls);
                assertEquals(0, auditHandler.updateCalls);
                assertEquals(1, pureEncryptHandler.insertCalls);
                assertEquals(0, pureEncryptHandler.updateCalls);
                assertTrue(auditHandler.insertSawPlaintext);
                assertEquals(1, encryptorManager.plaintextEncryptionCalls);
                RawRow insertedRow = rawRow(session.getConnection(), 1L);
                assertTrue(insertedRow.phone().startsWith(SecurityConstants.ENCRYPT_HEADER));
                // 写入完成后实体恢复明文，数据库保存密文
                assertEquals("13800000000", inserted.phone);
                assertNotEquals(inserted.phone, insertedRow.phone());
                assertEquals("insert-audit", insertedRow.auditValue());

                encryptorManager.reset();
                SecureEntity selected = mapper.selectById(1L).orElseThrow();
                assertEquals("13800000000", selected.phone);
                assertEquals("insert-audit", selected.auditValue);
                assertEquals(1, encryptorManager.decryptionCalls);

                encryptorManager.reset();
                SecureEntity updated = entity(1L, "updated", "13900000000");
                assertEquals(1, mapper.updateById(updated));
                assertEquals(1, auditHandler.updateCalls);
                assertEquals(1, pureEncryptHandler.updateCalls);
                assertTrue(auditHandler.updateSawPlaintext);
                assertEquals(1, encryptorManager.plaintextEncryptionCalls);
                RawRow updatedRow = rawRow(session.getConnection(), 1L);
                assertTrue(updatedRow.phone().startsWith(SecurityConstants.ENCRYPT_HEADER));
                // 更新完成后实体恢复明文，数据库保存密文
                assertEquals("13900000000", updated.phone);
                assertNotEquals(updated.phone, updatedRow.phone());
                assertEquals("update-audit", updatedRow.auditValue());

                encryptorManager.reset();
                assertEquals("13900000000", mapper.selectById(1L).orElseThrow().phone);
                assertEquals(1, encryptorManager.decryptionCalls);

                encryptorManager.reset();
                SecureEntity defaults = entity(2L, null, "13700000000");
                SecureEntity custom = entity(3L, "batch", "13700000001");
                assertEquals(2, mapper.insertBatchSelective(List.of(defaults, custom)));
                assertEquals(3, auditHandler.insertCalls);
                assertEquals(3, pureEncryptHandler.insertCalls);
                assertEquals(2, encryptorManager.plaintextEncryptionCalls);
                assertEquals("DEFAULT_NAME", rawRow(session.getConnection(), 2L).name());
                assertEquals("batch", rawRow(session.getConnection(), 3L).name());
                assertTrue(rawRow(session.getConnection(), 2L).phone().startsWith(SecurityConstants.ENCRYPT_HEADER));
                assertTrue(rawRow(session.getConnection(), 3L).phone().startsWith(SecurityConstants.ENCRYPT_HEADER));
                // 批量写入完成后实体同样恢复明文
                assertEquals("13700000000", defaults.phone);
                assertEquals("13700000001", custom.phone);
            }
        }
    }

    @Test
    void closedContext_canBeRebuiltWithNewSecurityBeans() {
        CountingEncryptorManager oldManager;
        ConfigurableApplicationContext oldContext = start(EnabledApplication.class, "pure_security_old", true);
        try {
            oldManager = oldContext.getBean(CountingEncryptorManager.class);
        } finally {
            oldContext.close();
        }

        try (ConfigurableApplicationContext newContext = start(EnabledApplication.class, "pure_security_new", true)) {
            assertSame(newContext, MybatisPureContextBridge.getApplicationContext());
            assertNotSame(oldManager, newContext.getBean(CountingEncryptorManager.class));
            assertSame(newContext.getBean(CountingEncryptorManager.class),
                    MybatisPureContextBridge.getBean(CountingEncryptorManager.class));
        }
    }

    private ConfigurableApplicationContext start(Class<?> applicationClass, String database, boolean enabled) {
        SpringApplicationBuilder builder = new SpringApplicationBuilder(applicationClass)
                .web(WebApplicationType.NONE)
                .properties(
                        "spring.main.banner-mode=off",
                        "spring.datasource.url=jdbc:h2:mem:" + database + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                        "spring.datasource.username=sa",
                        "spring.datasource.password=",
                        "spring.datasource.driver-class-name=org.h2.Driver",
                        "mybatis.type-aliases-package=" + TEST_PACKAGE,
                        "mybatis.configuration.map-underscore-to-camel-case=true");
        if (enabled) {
            builder.properties(
                    "common.security.mybatis-encryptor.enabled=true",
                    "common.security.mybatis-encryptor.algorithm=AES",
                    "common.security.mybatis-encryptor.password=1234567890abcdef",
                    "common.security.mybatis-encryptor.encode=BASE64",
                    "common.security.mybatis-encryptor.type-aliases-package=" + TEST_PACKAGE);
        }
        return builder.run();
    }

    private record RawRow(String name, String phone, String auditValue) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses = SecureEntityMapper.class)
    static class DisabledApplication {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses = SecureEntityMapper.class)
    static class EnabledApplication {

        @Bean
        CountingEncryptorManager countingEncryptorManager(EncryptorProperties properties) {
            return new CountingEncryptorManager(properties.getTypeAliasesPackage());
        }

        @Bean
        @Order(0)
        CountingAuditHandler countingAuditHandler() {
            return new CountingAuditHandler();
        }

        @Bean
        @Order(Ordered.LOWEST_PRECEDENCE)
        CountingPureEncryptAuditFillHandler countingPureEncryptAuditFillHandler(
                CountingEncryptorManager encryptorManager, EncryptorProperties properties) {
            return new CountingPureEncryptAuditFillHandler(encryptorManager, properties);
        }
    }

    /** 统计 Pure 加密钩子自身的执行次数。 */
    public static class CountingPureEncryptAuditFillHandler extends PureEncryptAuditFillHandler {

        private int insertCalls;
        private int updateCalls;

        public CountingPureEncryptAuditFillHandler(EncryptorManager encryptorManager,
                                                   EncryptorProperties properties) {
            super(encryptorManager, properties);
        }

        @Override
        public void fillInsert(Object entity, EntityMetadata metadata) {
            insertCalls++;
            super.fillInsert(entity, metadata);
        }

        @Override
        public void fillUpdate(Object entity, EntityMetadata metadata) {
            updateCalls++;
            super.fillUpdate(entity, metadata);
        }
    }

    /** 普通审计处理器，验证与加密钩子的调用次数。 */
    public static class CountingAuditHandler implements AuditFillHandler {

        private int insertCalls;
        private int updateCalls;
        private boolean insertSawPlaintext;
        private boolean updateSawPlaintext;

        @Override
        public void fillInsert(Object entity, EntityMetadata metadata) {
            insertCalls++;
            SecureEntity secureEntity = (SecureEntity) entity;
            insertSawPlaintext = !CountingEncryptorManager.hasEncryptHeader(secureEntity.phone);
            secureEntity.auditValue = "insert-audit";
        }

        @Override
        public void fillUpdate(Object entity, EntityMetadata metadata) {
            updateCalls++;
            SecureEntity secureEntity = (SecureEntity) entity;
            updateSawPlaintext = !CountingEncryptorManager.hasEncryptHeader(secureEntity.phone);
            secureEntity.auditValue = "update-audit";
        }
    }

    /** 只统计真正收到明文或密文的加解密调用，ENC_ 重入不计为二次加密。 */
    public static class CountingEncryptorManager extends EncryptorManager {

        private int plaintextEncryptionCalls;
        private int decryptionCalls;

        public CountingEncryptorManager(String typeAliasesPackage) {
            super(typeAliasesPackage);
        }

        private static boolean hasEncryptHeader(String value) {
            return value.regionMatches(true, 0, SecurityConstants.ENCRYPT_HEADER, 0,
                    SecurityConstants.ENCRYPT_HEADER.length());
        }

        @Override
        public String encrypt(String value, EncryptContext context) {
            if (value != null && !value.isBlank() && !hasEncryptHeader(value)) {
                plaintextEncryptionCalls++;
            }
            return super.encrypt(value, context);
        }

        @Override
        public String decrypt(String value, EncryptContext context) {
            if (value != null && hasEncryptHeader(value)) {
                decryptionCalls++;
            }
            return super.decrypt(value, context);
        }

        private void reset() {
            plaintextEncryptionCalls = 0;
            decryptionCalls = 0;
        }
    }
}
