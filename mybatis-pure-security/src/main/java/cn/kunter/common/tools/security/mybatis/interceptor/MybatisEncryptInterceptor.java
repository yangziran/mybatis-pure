package cn.kunter.common.tools.security.mybatis.interceptor;

import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.mybatis.core.MybatisFieldEncryptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.mybatis.dynamic.sql.insert.render.InsertStatementProvider;
import org.mybatis.dynamic.sql.insert.render.MultiRowInsertStatementProvider;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.Objects;

/**
 * MyBatis 入参加密拦截器
 * 在 SQL 参数绑定前拦截，自动识别带有 @EncryptField 注解的字段并执行加密。
 * 密文自动携带 ENC_ 头部标识，已加密字段不会二次加密。
 * @author nature
 * @version 1.0 2026/12/5
 */
@Intercepts({@Signature(type = ParameterHandler.class, method = "setParameters", args = {PreparedStatement.class})})
public class MybatisEncryptInterceptor implements Interceptor {

    private final MybatisFieldEncryptor fieldEncryptor;

    public MybatisEncryptInterceptor(EncryptorManager encryptorManager, EncryptorProperties defaultProperties) {
        this.fieldEncryptor = new MybatisFieldEncryptor(encryptorManager, defaultProperties);
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        List<Runnable> restorers = List.of();
        if (invocation.getTarget() instanceof ParameterHandler parameterHandler) {
            Object parameterObject = parameterHandler.getParameterObject();
            if (parameterObject instanceof InsertStatementProvider<?> provider) {
                restorers = fieldEncryptor.encrypt(provider.getRow());
            } else if (parameterObject instanceof MultiRowInsertStatementProvider<?> provider) {
                restorers = fieldEncryptor.encrypt(provider.getRecords());
            } else if (Objects.nonNull(parameterObject) && !(parameterObject instanceof String)) {
                restorers = fieldEncryptor.encrypt(parameterObject);
            }
        }
        try {
            // 参数绑定在 proceed 内完成，绑定期间实体保持密文
            return invocation.proceed();
        } finally {
            // 绑定完成后恢复实体明文，避免调用方持有的实体残留密文
            MybatisFieldEncryptor.restore(restorers);
        }
    }

}
