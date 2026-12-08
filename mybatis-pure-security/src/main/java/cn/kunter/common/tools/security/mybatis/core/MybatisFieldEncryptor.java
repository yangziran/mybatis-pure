package cn.kunter.common.tools.security.mybatis.core;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.core.EncryptContext;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.exception.SecurityException;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.lang.reflect.Field;
import java.util.*;

/**
 * MyBatis 实体字段共享加密组件，供参数拦截器与 Pure 审计钩子复用。
 */
@Slf4j
public class MybatisFieldEncryptor {

    private final EncryptorManager encryptorManager;
    private final EncryptorProperties defaultProperties;

    public MybatisFieldEncryptor(EncryptorManager encryptorManager, EncryptorProperties defaultProperties) {
        this.encryptorManager = encryptorManager;
        this.defaultProperties = defaultProperties;
    }

    /**
     * 执行字段恢复动作（与加密顺序相反），单个字段恢复失败仅记录日志并继续，
     * 避免 finally 中的恢复异常掩盖原始业务异常
     * @param restorers 加密时返回的恢复动作列表
     */
    public static void restore(List<Runnable> restorers) {
        if (restorers == null || restorers.isEmpty()) {
            return;
        }
        for (int i = restorers.size() - 1; i >= 0; i--) {
            try {
                restorers.get(i).run();
            } catch (RuntimeException e) {
                log.error("[安全模块] 恢复实体加密字段原值失败", e);
            }
        }
    }

    /**
     * 递归处理原 MyBatis 支持的 POJO、Map 和 List 参数。
     * 加密会临时改写实体字段，返回值中的恢复动作必须在 SQL 参数绑定完成后执行，
     * 保证调用方持有的实体恢复为明文；加密中途失败时自动回滚本次已修改的字段。
     * @param sourceObject 待加密对象
     * @return 字段恢复动作列表（按加密顺序），无字段被修改时为空列表
     */
    public List<Runnable> encrypt(Object sourceObject) {
        List<Runnable> restorers = new ArrayList<>();
        try {
            encryptInternal(sourceObject, restorers);
        } catch (RuntimeException e) {
            // 失败回滚：恢复本次已加密的字段，避免实体残留半加密状态
            restore(restorers);
            throw e;
        }
        return restorers;
    }

    private void encryptInternal(Object sourceObject, List<Runnable> restorers) {
        if (Objects.isNull(sourceObject)) {
            return;
        }

        if (sourceObject instanceof Map<?, ?> map) {
            map.values().forEach(value -> encryptInternal(value, restorers));
            return;
        }

        if (sourceObject instanceof List<?> list) {
            list.forEach(value -> encryptInternal(value, restorers));
            return;
        }

        Set<Field> fields = encryptorManager.getFieldCache(sourceObject.getClass());
        if (fields.isEmpty()) {
            return;
        }

        for (Field field : fields) {
            try {
                Object val = field.get(sourceObject);
                if (Objects.nonNull(val)) {
                    String originalValue = String.valueOf(val);
                    String encryptedValue = this.encryptField(originalValue, field);
                    // ENC_ 幂等：值未变化（已加密或空白）时不记录恢复动作
                    if (!encryptedValue.equals(originalValue)) {
                        field.set(sourceObject, encryptedValue);
                        restorers.add(() -> {
                            try {
                                field.set(sourceObject, originalValue);
                            } catch (IllegalAccessException e) {
                                throw new SecurityException("恢复实体加密字段原值失败: " + field.getName(), e);
                            }
                        });
                    }
                }
            } catch (Exception e) {
                log.error("[安全模块] MyBatis字段加密失败, className: {}, fieldName: {}",
                        sourceObject.getClass().getCanonicalName(), field.getName(), e);
                throw new SecurityException("MyBatis字段加密失败: " + field.getName(), e);
            }
        }
    }

    private String encryptField(String value, Field field) {
        if (StringUtils.isBlank(value)) {
            return value;
        }

        EncryptField encryptField = field.getAnnotation(EncryptField.class);
        EncryptContext context = new EncryptContext();

        AlgorithmType algorithm = encryptField.algorithm() == AlgorithmType.DEFAULT ? defaultProperties.getAlgorithm() :
                encryptField.algorithm();
        if (Objects.isNull(algorithm) || algorithm == AlgorithmType.DEFAULT) {
            algorithm = defaultProperties.getSuite().getSymmetricType();
        }
        context.setAlgorithm(algorithm);
        context.setEncode(encryptField.encode() == EncodeType.DEFAULT ? defaultProperties.getEncode() :
                encryptField.encode());

        context.setPassword(StringUtils.defaultIfBlank(encryptField.password(), defaultProperties.getPassword()));
        context.setPublicKey(StringUtils.defaultIfBlank(encryptField.publicKey(), defaultProperties.getPublicKey()));
        context.setPrivateKey(StringUtils.defaultIfBlank(encryptField.privateKey(), defaultProperties.getPrivateKey()));

        return encryptorManager.encrypt(value, context);
    }

}
