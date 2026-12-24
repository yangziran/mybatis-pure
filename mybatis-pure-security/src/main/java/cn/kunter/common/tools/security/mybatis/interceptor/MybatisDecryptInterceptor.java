package cn.kunter.common.tools.security.mybatis.interceptor;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.core.EncryptContext;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.exception.SecurityException;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.executor.resultset.ResultSetHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;

import java.io.IOException;
import java.lang.reflect.Field;
import java.sql.Statement;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * MyBatis 出参解密拦截器
 * 拦截查询结果集，自动识别带有 @EncryptField 注解的字段并执行解密逻辑。
 * 仅处理携带 ENC_ 头部标识的密文，其余字段值原样保留；
 * 解密失败抛出 {@link SecurityException} 快速失败，禁止返回密文或部分解密对象。
 * 游标结果通过惰性包装逐条解密，不提前消费结果集，关闭与状态查询均委托原游标。
 * 存储过程 handleOutputParameters 的输出容器依赖具体 MyBatis 执行环境，不读取容器内部字段，调用方需显式解密。
 * @author nature
 * @version 1.0 2026/12/5
 */
@RequiredArgsConstructor
@Intercepts({
    @Signature(type = ResultSetHandler.class, method = "handleResultSets", args = {Statement.class}),
    @Signature(type = ResultSetHandler.class, method = "handleCursorResultSets", args = {Statement.class})
})
public class MybatisDecryptInterceptor implements Interceptor {

    private final EncryptorManager encryptorManager;
    private final EncryptorProperties defaultProperties;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        // 执行 SQL 获取原始结果集
        Object result = invocation.proceed();
        if (Objects.isNull(result)) {
            return null;
        }
        if (result instanceof Cursor<?> cursor) {
            return new DecryptingCursor<>(cursor);
        }

        // 递归处理结果对象进行解密
        this.decryptHandler(result);
        return result;
    }

    /**
     * 递归解密处理
     * 支持 Map、List 及普通 POJO 对象的深度扫描。
     */
    private void decryptHandler(Object sourceObject) {
        if (Objects.isNull(sourceObject)) {
            return;
        }

        // 1. 处理 Map 类型结果
        if (sourceObject instanceof Map<?, ?> map) {
            map.values().forEach(this::decryptHandler);
            return;
        }

        // 2. 处理 List 类型结果
        if (sourceObject instanceof List<?> list) {
            list.forEach(this::decryptHandler);
            return;
        }

        // 3. 处理 POJO 对象字段解密
        Set<Field> fields = encryptorManager.getFieldCache(sourceObject.getClass());
        if (fields.isEmpty()) {
            return;
        }

        for (Field field : fields) {
            try {
                Object val = field.get(sourceObject);
                if (Objects.nonNull(val)) {
                    field.set(sourceObject, this.decryptField(String.valueOf(val), field));
                }
            } catch (Exception e) {
                // 解密失败必须快速失败：吞掉异常会把 ENC_ 密文或半解密对象静默返回给业务方
                throw new SecurityException("[安全模块] MyBatis字段解密失败, className: "
                        + sourceObject.getClass().getCanonicalName() + ", field: " + field.getName(), e);
            }
        }
    }

    /**
     * 执行具体字段的解密逻辑
     * 优先使用注解指定的配置，若无则回退至全局默认配置。
     */
    private String decryptField(String value, Field field) {
        if (StringUtils.isBlank(value)) {
            return value;
        }

        EncryptField encryptField = field.getAnnotation(EncryptField.class);
        EncryptContext context = new EncryptContext();

        // 策略注入：注解配置优先级 > 全局配置优先级；全局未指定算法时回退跟随当前密码学套件的对称算法
        AlgorithmType algorithm = encryptField.algorithm() == AlgorithmType.DEFAULT ? defaultProperties.getAlgorithm() :
                encryptField.algorithm();
        if (Objects.isNull(algorithm) || algorithm == AlgorithmType.DEFAULT) {
            algorithm = defaultProperties.getSuite().getSymmetricType();
        }
        context.setAlgorithm(algorithm);
        context.setEncode(encryptField.encode() == EncodeType.DEFAULT ? defaultProperties.getEncode() :
                encryptField.encode());

        // 秘钥注入
        context.setPassword(StringUtils.defaultIfBlank(encryptField.password(), defaultProperties.getPassword()));
        context.setPrivateKey(StringUtils.defaultIfBlank(encryptField.privateKey(), defaultProperties.getPrivateKey()));
        context.setPublicKey(StringUtils.defaultIfBlank(encryptField.publicKey(), defaultProperties.getPublicKey()));

        return encryptorManager.decrypt(value, context);
    }

    /**
     * 惰性解密游标，仅在读取当前行时执行字段解密
     */
    @RequiredArgsConstructor
    private class DecryptingCursor<T> implements Cursor<T> {

        private final Cursor<T> delegate;

        @Override
        public Iterator<T> iterator() {
            Iterator<T> iterator = delegate.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                @Override
                public T next() {
                    T value = iterator.next();
                    decryptHandler(value);
                    return value;
                }

                @Override
                public void remove() {
                    iterator.remove();
                }
            };
        }

        @Override
        public boolean isOpen() {
            return delegate.isOpen();
        }

        @Override
        public boolean isConsumed() {
            return delegate.isConsumed();
        }

        @Override
        public int getCurrentIndex() {
            return delegate.getCurrentIndex();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

}
