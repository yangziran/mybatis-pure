package cn.kunter.common.tools.security.mybatis.interceptor;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.constant.SecurityConstants;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.exception.SecurityException;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.common.tools.security.util.EncryptUtils;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.ibatis.executor.resultset.ResultSetHandler;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.sql.CallableStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link MybatisDecryptInterceptor} 单元测试
 * 覆盖：注解字段解密往返、非 ENC_ 值原样保留、DEFAULT 算法回退套件对称算法、Map/List 嵌套处理、父类字段解密。
 * @author nature
 * @version 1.0 2026/12/5
 */
class MybatisDecryptInterceptorTests {

    /** 测试用 AES 密钥（16 字节，满足 UTF-8 原始密钥协议） */
    private static final String AES_KEY = "1234567890abcdef";

    /** 测试用 SM4 密钥（必须为 16 字节） */
    private static final String SM4_KEY = "sm4key1234567890";

    private EncryptorManager encryptorManager;

    private EncryptorProperties properties;

    private MybatisDecryptInterceptor decryptInterceptor;

    private MybatisEncryptInterceptor encryptInterceptor;

    @BeforeEach
    void setUp() {
        encryptorManager = new EncryptorManager();
        properties = new EncryptorProperties();
        properties.setAlgorithm(AlgorithmType.AES);
        properties.setPassword(AES_KEY);
        properties.setEncode(EncodeType.BASE64);
        decryptInterceptor = new MybatisDecryptInterceptor(encryptorManager, properties);
        encryptInterceptor = new MybatisEncryptInterceptor(encryptorManager, properties);
    }

    /**
     * 加解密往返：入参拦截器加密后的字段，经出参解密拦截器还原为明文
     */
    @Test
    void shouldRoundTripEncryptAndDecrypt() throws Throwable {
        User user = new User();
        user.setName("张三");
        user.setPhone("13800000000");

        // 入参方向加密（模拟落库前）
        encryptInterceptor.intercept(buildParameterInvocation(user));
        // 出参方向解密（模拟查询返回）
        Object result = decryptInterceptor.intercept(buildResultSetInvocation(user));

        assertEquals(List.of(user), result);
        assertEquals("13800000000", user.getPhone());
        assertEquals("张三", user.getName());
    }

    /**
     * 非 ENC_ 值原样保留：明文或历史未加密数据不被破坏
     */
    @Test
    void shouldKeepPlainValueWithoutEncryptHeader() throws Throwable {
        User user = new User();
        user.setPhone("13800000000");

        decryptInterceptor.intercept(buildResultSetInvocation(user));

        assertEquals("13800000000", user.getPhone());
    }

    /**
     * DEFAULT 算法回退：全局算法改为 SM4 时，加解密往返仍然一致
     */
    @Test
    void shouldRoundTripWithGlobalSm4Algorithm() throws Throwable {
        properties.setAlgorithm(AlgorithmType.SM4);
        properties.setPassword(SM4_KEY);

        User user = new User();
        user.setPhone("13800000000");

        encryptInterceptor.intercept(buildParameterInvocation(user));
        decryptInterceptor.intercept(buildResultSetInvocation(user));

        assertEquals("13800000000", user.getPhone());
    }

    /**
     * DEFAULT 算法回退：全局未指定算法时回退到套件对称算法（STD -> AES），与直接工具加密结果可互通解密
     */
    @Test
    void shouldDecryptSuiteFallbackCiphertext() throws Throwable {
        properties.setAlgorithm(null);

        User user = new User();
        user.setPhone(SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000000", AES_KEY));

        decryptInterceptor.intercept(buildResultSetInvocation(user));

        assertEquals("13800000000", user.getPhone());
    }

    /**
     * Map/List 嵌套处理：结果集中的 List 与 Map 结构内的 POJO 均被递归解密
     */
    @Test
    void shouldDecryptNestedListAndMap() throws Throwable {
        User user1 = new User();
        user1.setPhone(SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000001", AES_KEY));
        User user2 = new User();
        user2.setPhone(SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000002", AES_KEY));

        Map<String, Object> row = new HashMap<>();
        row.put("user", user2);
        List<Object> result = new ArrayList<>();
        result.add(user1);
        result.add(row);

        decryptInterceptor.intercept(buildResultSetInvocation(result));

        assertEquals("13800000001", user1.getPhone());
        assertEquals("13800000002", user2.getPhone());
    }

    /**
     * 父类字段解密：父类与子类中标注 @EncryptField 的字段均被解密
     */
    @Test
    void shouldDecryptSuperclassField() throws Throwable {
        SubUser subUser = new SubUser();
        subUser.setPhone(SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("13800000000", AES_KEY));
        subUser.setAddress(SecurityConstants.ENCRYPT_HEADER + EncryptUtils.encryptByAes("北京市海淀区", AES_KEY));
        subUser.setEmail("test@example.com");

        decryptInterceptor.intercept(buildResultSetInvocation(subUser));

        assertEquals("13800000000", subUser.getPhone());
        assertEquals("北京市海淀区", subUser.getAddress());
        assertEquals("test@example.com", subUser.getEmail());
    }

    /**
     * 解密失败快速失败：损坏密文必须抛出 SecurityException，禁止静默返回密文或半解密对象
     */
    @Test
    void shouldFailFastWhenDecryptFails() {
        User user = new User();
        user.setName("张三");
        user.setPhone(SecurityConstants.ENCRYPT_HEADER + "corrupted-ciphertext!!");

        SecurityException ex = assertThrows(SecurityException.class,
                () -> decryptInterceptor.intercept(buildResultSetInvocation(user)));
        assertTrue(ex.getMessage().contains("field: phone"), "异常信息必须定位到失败字段: " + ex.getMessage());
    }

    /**
     * 空值与空白值处理：null 字段跳过，空白字符串保持原样
     */
    @Test
    void shouldSkipNullAndBlankValue() throws Throwable {
        User user = new User();
        user.setPhone(" ");

        decryptInterceptor.intercept(buildResultSetInvocation(user));

        assertEquals(" ", user.getPhone());
        assertNull(user.getEmail());
    }

    /**
     * 构造入参方向 Invocation（复用入参拦截器完成加密前置）
     */
    private Invocation buildParameterInvocation(Object parameterObject) throws Exception {
        org.apache.ibatis.executor.parameter.ParameterHandler handler =
                new org.apache.ibatis.executor.parameter.ParameterHandler() {

                    @Override
                    public Object getParameterObject() {
                        return parameterObject;
                    }

                    @Override
                    public void setParameters(java.sql.PreparedStatement ps) {
                        // 测试桩：不执行任何参数绑定
                    }

                };
        Method method = org.apache.ibatis.executor.parameter.ParameterHandler.class.getMethod("setParameters",
                java.sql.PreparedStatement.class);
        return new Invocation(handler, method, new Object[]{null});
    }

    /**
     * 构造出参方向 Invocation（ResultSetHandler#handleResultSets 语义桩，直接返回预置结果集）
     */
    private Invocation buildResultSetInvocation(Object result) throws Exception {
        StubResultSetHandler handler = new StubResultSetHandler(result);
        Method method = ResultSetHandler.class.getMethod("handleResultSets", Statement.class);
        return new Invocation(handler, method, new Object[]{null});
    }

    /**
     * ResultSetHandler 测试桩：handleResultSets 直接返回预置结果对象
     */
    private record StubResultSetHandler(Object result) implements ResultSetHandler {

        @Override
        @SuppressWarnings("unchecked")
        public <E> List<E> handleResultSets(Statement stmt) {
            // 单个 POJO 包装为 List，集合结果原样返回
            if (result instanceof List<?> list) {
                return (List<E>) list;
            }
            List<E> rows = new ArrayList<>();
            rows.add((E) result);
            return rows;
        }

        @Override
        public <E> org.apache.ibatis.cursor.Cursor<E> handleCursorResultSets(Statement stmt) {
            return null;
        }

        @Override
        public void handleOutputParameters(CallableStatement cs) {
            // 测试桩：无输出参数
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

        /** 邮箱（未标注注解，保持明文） */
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
