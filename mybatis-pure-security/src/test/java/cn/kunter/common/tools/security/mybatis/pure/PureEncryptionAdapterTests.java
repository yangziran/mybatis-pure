package cn.kunter.common.tools.security.mybatis.pure;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.constant.SecurityConstants;
import cn.kunter.common.tools.security.core.EncryptContext;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.mybatis.interceptor.MybatisEncryptInterceptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.SqlColumn;
import org.mybatis.dynamic.sql.SqlTable;
import org.mybatis.dynamic.sql.insert.render.InsertStatementProvider;
import org.mybatis.dynamic.sql.insert.render.MultiRowInsertStatementProvider;
import org.mybatis.dynamic.sql.render.RenderingStrategies;

import java.lang.reflect.Method;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mybatis.dynamic.sql.SqlBuilder.insert;
import static org.mybatis.dynamic.sql.SqlBuilder.insertMultiple;

/** Pure Insert Provider 解包与按实体加密钩子测试。 */
class PureEncryptionAdapterTests {

    private static final String AES_KEY = "1234567890abcdef";
    private static final SqlTable USER_TABLE = SqlTable.of("pure_user");
    private static final SqlColumn<String> PHONE = USER_TABLE.column("phone");

    private CountingEncryptorManager encryptorManager;
    private MybatisEncryptInterceptor interceptor;
    private PureEncryptAuditFillHandler auditFillHandler;

    @BeforeEach
    void setUp() {
        encryptorManager = new CountingEncryptorManager();
        EncryptorProperties properties = new EncryptorProperties();
        properties.setAlgorithm(AlgorithmType.AES);
        properties.setPassword(AES_KEY);
        properties.setEncode(EncodeType.BASE64);
        interceptor = new MybatisEncryptInterceptor(encryptorManager, properties);
        auditFillHandler = new PureEncryptAuditFillHandler(encryptorManager, properties);
    }

    @Test
    void shouldEncryptRowFromSingleInsertProvider() throws Throwable {
        User user = new User("13800000000");
        InsertStatementProvider<User> provider = insert(user)
                .into(USER_TABLE)
                .map(PHONE).toProperty("phone")
                .build()
                .render(RenderingStrategies.MYBATIS3);

        AtomicReference<String> boundPhone = new AtomicReference<>();
        invokeIntercept(provider, () -> boundPhone.set(user.getPhone()));

        // 参数绑定期间为密文，绑定完成后实体恢复明文
        assertTrue(boundPhone.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertEquals("13800000000", user.getPhone());
        assertEquals(1, encryptorManager.plaintextEncryptionCalls);
    }

    @Test
    void shouldEncryptRecordsFromMultiRowInsertProvider() throws Throwable {
        User first = new User("13800000001");
        User second = new User("13800000002");
        MultiRowInsertStatementProvider<User> provider = insertMultiple(List.of(first, second))
                .into(USER_TABLE)
                .map(PHONE).toProperty("phone")
                .build()
                .render(RenderingStrategies.MYBATIS3);

        AtomicReference<String> boundFirst = new AtomicReference<>();
        AtomicReference<String> boundSecond = new AtomicReference<>();
        invokeIntercept(provider, () -> {
            boundFirst.set(first.getPhone());
            boundSecond.set(second.getPhone());
        });

        assertTrue(boundFirst.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertTrue(boundSecond.get().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertEquals("13800000001", first.getPhone());
        assertEquals("13800000002", second.getPhone());
        assertEquals(2, encryptorManager.plaintextEncryptionCalls);
    }

    @Test
    void shouldSupportPureInsertAndUpdateEntityHooks() {
        User inserted = new User("13800000000");
        User updated = new User("13800000001");

        auditFillHandler.fillInsert(inserted, null);
        auditFillHandler.fillUpdate(updated, null);

        // 填充阶段实体临时处于密文状态（供 SQL 构建/绑定使用）
        assertEncrypted(inserted);
        assertEncrypted(updated);
        assertEquals(2, encryptorManager.plaintextEncryptionCalls);

        // 写入完成后的配对回调恢复实体明文
        auditFillHandler.afterWrite(inserted, null);
        auditFillHandler.afterWrite(updated, null);
        assertEquals("13800000000", inserted.getPhone());
        assertEquals("13800000001", updated.getPhone());
    }

    @Test
    void shouldNotEncryptTwiceWhenAuditHookAndProviderBothRun() throws Throwable {
        User user = new User("13800000000");
        auditFillHandler.fillInsert(user, null);
        String ciphertext = user.getPhone();
        InsertStatementProvider<User> provider = insert(user)
                .into(USER_TABLE)
                .map(PHONE).toProperty("phone")
                .build()
                .render(RenderingStrategies.MYBATIS3);

        AtomicReference<String> boundPhone = new AtomicReference<>();
        invokeIntercept(provider, () -> boundPhone.set(user.getPhone()));
        auditFillHandler.fillUpdate(user, null);

        // 审计钩子加密后，参数拦截器与二次填充均不会重复加密
        assertEquals(ciphertext, boundPhone.get());
        assertEquals(ciphertext, user.getPhone());
        assertEquals(1, encryptorManager.plaintextEncryptionCalls);

        // afterWrite 配对恢复明文
        auditFillHandler.afterWrite(user, null);
        assertEquals("13800000000", user.getPhone());
    }

    private void assertEncrypted(User user) {
        assertTrue(user.getPhone().startsWith(SecurityConstants.ENCRYPT_HEADER));
        assertTrue(user.getPhone().length() > SecurityConstants.ENCRYPT_HEADER.length());
    }

    private void invokeIntercept(Object parameterObject, Runnable bindingProbe) throws Throwable {
        ParameterHandler handler = new ParameterHandler() {
            @Override
            public Object getParameterObject() {
                return parameterObject;
            }

            @Override
            public void setParameters(PreparedStatement ps) {
                // 仅验证参数解包，不执行真实绑定；探针用于观测绑定时刻的字段值
                if (bindingProbe != null) {
                    bindingProbe.run();
                }
            }
        };
        Method method = ParameterHandler.class.getMethod("setParameters", PreparedStatement.class);
        interceptor.intercept(new Invocation(handler, method, new Object[]{null}));
    }

    static class User {

        @EncryptField
        private String phone;

        User(String phone) {
            this.phone = phone;
        }

        String getPhone() {
            return phone;
        }
    }

    private static class CountingEncryptorManager extends EncryptorManager {

        private int plaintextEncryptionCalls;

        @Override
        public String encrypt(String value, EncryptContext context) {
            if (value != null && !value.isBlank() &&
                    !value.regionMatches(true, 0, SecurityConstants.ENCRYPT_HEADER, 0,
                            SecurityConstants.ENCRYPT_HEADER.length())) {
                plaintextEncryptionCalls++;
            }
            return super.encrypt(value, context);
        }
    }
}
