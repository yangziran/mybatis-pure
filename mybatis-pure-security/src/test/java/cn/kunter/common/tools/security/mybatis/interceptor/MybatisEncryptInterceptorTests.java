package cn.kunter.common.tools.security.mybatis.interceptor;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.constant.SecurityConstants;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.CryptoSuite;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.exception.SecurityException;
import cn.kunter.common.tools.security.mybatis.config.EncryptorAutoConfiguration;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.common.tools.security.mybatis.pure.PureEncryptAuditFillHandler;
import cn.kunter.common.tools.security.util.EncryptUtils;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.lang.reflect.Method;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link MybatisEncryptInterceptor} 单元测试
 * 覆盖：注解字段加密、ENC_ 前缀幂等、DEFAULT 算法回退套件对称算法、Map/List 嵌套处理、父类字段加密。
 * @author nature
 * @version 1.0 2026/12/5
 */
class MybatisEncryptInterceptorTests {

    /** 测试用 AES 密钥（16 字节，满足 UTF-8 原始密钥协议） */
    private static final String AES_KEY = "1234567890abcdef";

    /** 测试用 SM4 密钥（必须为 16 字节） */
    private static final String SM4_KEY = "sm4key1234567890";

    private EncryptorManager encryptorManager;

    private EncryptorProperties properties;

    private MybatisEncryptInterceptor interceptor;

    @BeforeEach
    void setUp() {
        encryptorManager = new EncryptorManager();
        properties = new EncryptorProperties();
        properties.setAlgorithm(AlgorithmType.AES);
        properties.setPassword(AES_KEY);
        properties.setEncode(EncodeType.BASE64);
        interceptor = new MybatisEncryptInterceptor(encryptorManager, properties);
    }

    /**
     * 默认关闭时不注册加解密管理器和拦截器
     */
    @Test
    void shouldNotRegisterEncryptorBeansByDefault() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(EncryptorAutoConfiguration.class);
            context.refresh();

            assertEquals(0, context.getBeanNamesForType(EncryptorManager.class).length);
            assertEquals(0, context.getBeanNamesForType(MybatisEncryptInterceptor.class).length);
            assertEquals(0, context.getBeanNamesForType(MybatisDecryptInterceptor.class).length);
            assertEquals(0, context.getBeanNamesForType(PureEncryptAuditFillHandler.class).length);
        }
    }

    /**
     * 显式开启后注册加解密管理器和两个拦截器
     */
    @Test
    void shouldRegisterEncryptorBeansWhenEnabled() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("common.security.mybatis-encryptor.enabled", "true")));
            context.register(EncryptorAutoConfiguration.class);
            context.refresh();

            assertNotNull(context.getBean(EncryptorManager.class));
            assertNotNull(context.getBean(MybatisEncryptInterceptor.class));
            assertNotNull(context.getBean(MybatisDecryptInterceptor.class));
            assertNotNull(context.getBean(PureEncryptAuditFillHandler.class));
        }
    }

    /**
     * 注解字段加密：参数绑定期间带 @EncryptField 的字段为 ENC_ 前缀密文、未标注字段保持原样；
     * 绑定完成后实体恢复明文，调用方不残留密文
     */
    @Test
    void shouldEncryptAnnotatedFieldOnly() throws Throwable {
        User user = new User();
        user.setName("张三");
        user.setPhone("13800000000");

        AtomicReference<String> boundPhone = new AtomicReference<>();
        AtomicReference<String> boundName = new AtomicReference<>();
        invokeIntercept(user, () -> {
            boundPhone.set(user.getPhone());
            boundName.set(user.getName());
        });

        // 参数绑定期间：加密字段为密文，未标注字段保持原样
        assertTrue(boundPhone.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertNotEquals("13800000000", boundPhone.get());
        assertEquals("张三", boundName.get());
        // 绑定完成后：实体恢复明文
        assertEquals("13800000000", user.getPhone());
        assertEquals("张三", user.getName());
    }

    /**
     * ENC_ 前缀幂等：真实密文经当前上下文验证后保持原值，不会二次加密
     */
    @Test
    void shouldSkipValueWithEncryptHeader() throws Throwable {
        User user = new User();
        String encrypted = SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000000", AES_KEY);
        user.setPhone(encrypted);

        AtomicReference<String> boundPhone = new AtomicReference<>();
        invokeIntercept(user, () -> boundPhone.set(user.getPhone()));

        assertEquals(encrypted, boundPhone.get());
        assertEquals(encrypted, user.getPhone());
    }

    /**
     * 伪造 ENC_ 明文必须在参数绑定前失败，下游 SQL 不得执行
     */
    @Test
    void shouldRejectForgedEncryptHeaderBeforeSql() throws Exception {
        User user = new User();
        String forged = SecurityConstants.ENCRYPT_HEADER + "forged-plaintext";
        user.setPhone(forged);
        StubParameterHandler handler = new StubParameterHandler(user);
        Invocation invocation = buildInvocation(handler);

        assertThrows(SecurityException.class, () -> interceptor.intercept(invocation));
        assertEquals(forged, user.getPhone());
        assertFalse(handler.proceeded().get(), "伪造密文不得进入 SQL 参数绑定");
    }

    /**
     * DEFAULT 算法回退：注解未指定算法时取全局配置算法
     */
    @Test
    void shouldFallbackToGlobalAlgorithm() throws Throwable {
        properties.setAlgorithm(AlgorithmType.SM4);
        properties.setPassword(SM4_KEY);

        User user = new User();
        user.setPhone("13800000000");

        AtomicReference<String> boundPhone = new AtomicReference<>();
        invokeIntercept(user, () -> boundPhone.set(user.getPhone()));

        // 与直接使用 SM4 工具加密的密文一致（ECB 确定性加密），证明回退到了全局 SM4 配置
        String expected = SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptBySm4("13800000000", SM4_KEY);
        assertEquals(expected, boundPhone.get());
        assertEquals("13800000000", user.getPhone());
    }

    /**
     * DEFAULT 算法回退：全局也未指定算法时回退到密码学套件配应对称算法（STD 套件 -> AES）
     */
    @Test
    void shouldFallbackToSuiteSymmetricAlgorithm() throws Throwable {
        properties.setAlgorithm(null);
        properties.setSuite(CryptoSuite.STD);

        User user = new User();
        user.setPhone("13800000000");

        AtomicReference<String> boundPhone = new AtomicReference<>();
        invokeIntercept(user, () -> boundPhone.set(user.getPhone()));

        String expected = SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000000", AES_KEY);
        assertEquals(expected, boundPhone.get());
        assertEquals("13800000000", user.getPhone());
    }

    /**
     * Map/List 嵌套处理：多参数 Map 包装及批量 List 内的 POJO 均被递归加密
     */
    @Test
    void shouldEncryptNestedMapAndList() throws Throwable {
        User user1 = new User();
        user1.setPhone("13800000001");
        User user2 = new User();
        user2.setPhone("13800000002");

        List<User> list = new ArrayList<>();
        list.add(user2);
        Map<String, Object> parameterObject = new HashMap<>();
        parameterObject.put("user", user1);
        parameterObject.put("list", list);

        AtomicReference<String> boundPhone1 = new AtomicReference<>();
        AtomicReference<String> boundPhone2 = new AtomicReference<>();
        invokeIntercept(parameterObject, () -> {
            boundPhone1.set(user1.getPhone());
            boundPhone2.set(user2.getPhone());
        });

        // 参数绑定期间：嵌套对象均为密文
        assertTrue(boundPhone1.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertTrue(boundPhone2.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        // 绑定完成后：全部恢复明文
        assertEquals("13800000001", user1.getPhone());
        assertEquals("13800000002", user2.getPhone());
    }

    /**
     * 父类字段加密：父类中标注 @EncryptField 的字段同样被识别并加密，未标注字段不受影响
     */
    @Test
    void shouldEncryptSuperclassField() throws Throwable {
        SubUser subUser = new SubUser();
        subUser.setPhone("13800000000");
        subUser.setEmail("test@example.com");
        subUser.setAddress("北京市海淀区");

        AtomicReference<String> boundPhone = new AtomicReference<>();
        AtomicReference<String> boundAddress = new AtomicReference<>();
        invokeIntercept(subUser, () -> {
            boundPhone.set(subUser.getPhone());
            boundAddress.set(subUser.getAddress());
        });

        // 参数绑定期间：父类与子类加密字段均为密文
        assertTrue(boundPhone.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertTrue(boundAddress.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        // 绑定完成后：恢复明文，未标注注解的字段始终为明文
        assertEquals("13800000000", subUser.getPhone());
        assertEquals("北京市海淀区", subUser.getAddress());
        assertEquals("test@example.com", subUser.getEmail());
    }

    /**
     * 空值与空白值处理：null 字段跳过，空白字符串保持原样
     */
    @Test
    void shouldSkipNullAndBlankValue() throws Throwable {
        User user = new User();
        user.setPhone(" ");

        invokeIntercept(user);

        assertEquals(" ", user.getPhone());
        assertNull(user.getEmail());
    }

    /**
     * 纯 String 参数不触发加密处理
     */
    @Test
    void shouldIgnorePlainStringParameter() throws Throwable {
        // 不抛异常即视为通过（String 参数被直接过滤）
        invokeIntercept("plainStringParameter");
    }

    /**
     * 加密失败必须阻断 SQL：非法密钥导致异常上抛，字段保持原值且下游方法未执行
     */
    @Test
    void shouldRejectSqlWhenEncryptionFails() throws Exception {
        properties.setPassword("illegal-key");
        User user = new User();
        user.setPhone("13800000000");
        StubParameterHandler handler = new StubParameterHandler(user);
        Invocation invocation = buildInvocation(handler);

        assertThrows(SecurityException.class, () -> interceptor.intercept(invocation));
        assertEquals("13800000000", user.getPhone());
        assertFalse(handler.proceeded().get());
    }

    /**
     * Map/List 嵌套参数的加密异常同样向上传播，不被递归处理吞掉
     */
    @Test
    void shouldRejectNestedSqlWhenEncryptionFails() throws Exception {
        properties.setPassword("illegal-key");
        User user = new User();
        user.setPhone("13800000000");
        Map<String, Object> parameterObject = new HashMap<>();
        parameterObject.put("users", List.of(user));
        StubParameterHandler handler = new StubParameterHandler(parameterObject);
        Invocation invocation = buildInvocation(handler);

        assertThrows(SecurityException.class, () -> interceptor.intercept(invocation));
        assertEquals("13800000000", user.getPhone());
        assertFalse(handler.proceeded().get());
    }

    /**
     * 构造 Invocation 并触发拦截器（ParameterHandler#setParameters 语义桩，不执行真实参数绑定）
     */
    private void invokeIntercept(Object parameterObject) throws Throwable {
        invokeIntercept(parameterObject, null);
    }

    /**
     * 构造 Invocation 并触发拦截器，bindingProbe 在参数绑定时刻执行（用于观测绑定期间的字段值）
     */
    private void invokeIntercept(Object parameterObject, Runnable bindingProbe) throws Throwable {
        StubParameterHandler handler = new StubParameterHandler(parameterObject, bindingProbe);
        interceptor.intercept(buildInvocation(handler));
    }

    /**
     * 构造带执行标记的 MyBatis 调用
     */
    private Invocation buildInvocation(StubParameterHandler handler) throws NoSuchMethodException {
        Method method = ParameterHandler.class.getMethod("setParameters", PreparedStatement.class);
        return new Invocation(handler, method, new Object[]{null});
    }

    /**
     * ParameterHandler 测试桩：记录下游参数绑定方法是否被调用，并可挂接绑定时刻探针
     */
    private record StubParameterHandler(Object parameterObject, AtomicBoolean proceeded,
                                        Runnable bindingProbe) implements ParameterHandler {

        private StubParameterHandler(Object parameterObject) {
            this(parameterObject, null);
        }

        private StubParameterHandler(Object parameterObject, Runnable bindingProbe) {
            this(parameterObject, new AtomicBoolean(), bindingProbe);
        }

        @Override
        public Object getParameterObject() {
            return parameterObject;
        }

        @Override
        public void setParameters(PreparedStatement ps) {
            if (bindingProbe != null) {
                bindingProbe.run();
            }
            proceeded.set(true);
        }

    }

    /**
     * 测试实体：手机号加密、姓名明文
     */
    @Data
    static class User {

        /** 姓名（未标注注解，不参与加解密） */
        private String name;

        /** 手机号（注解默认配置，跟随全局/套件回退） */
        @EncryptField
        private String phone;

        /** 邮箱（供子类继承场景的空值校验） */
        private String email;

    }

    /**
     * 测试实体：继承父类并追加加密字段
     */
    @Data
    @EqualsAndHashCode(callSuper = true)
    static class SubUser extends User {

        /** 子类加密字段 */
        @EncryptField
        private String address;

    }

}
