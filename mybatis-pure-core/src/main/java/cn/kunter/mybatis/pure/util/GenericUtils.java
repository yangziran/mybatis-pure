package cn.kunter.mybatis.pure.util;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.Map;

/**
 * 泛型工具类 提供泛型类型的解析与处理功能
 */
public interface GenericUtils {

    /**
     * 解析目标类的泛型参数类型
     * @param clazz 当前类
     * @param targetClass 目标父类或接口类
     * @return 泛型参数类型数组，若未找到则返回 null
     */
    public static Type[] resolveTypeArguments(Class<?> clazz, Class<?> targetClass) {
        return resolveTypeArguments(clazz, targetClass, Map.of());
    }

    /**
     * 解析继承字段在当前实体中的实际原生类型
     * @param entityType 实体类型
     * @param field 字段
     * @return 解析后的原生类型
     */
    static Class<?> resolveFieldType(Class<?> entityType, Field field) {
        Map<TypeVariable<?>, Type> mappings = new HashMap<>();
        Class<?> current = entityType;
        while (current != null && current != field.getDeclaringClass()) {
            Type genericSuperclass = current.getGenericSuperclass();
            if (genericSuperclass instanceof ParameterizedType parameterizedType
                    && parameterizedType.getRawType() instanceof Class<?> rawSuperclass) {
                TypeVariable<?>[] variables = rawSuperclass.getTypeParameters();
                Type[] arguments = parameterizedType.getActualTypeArguments();
                for (int i = 0; i < variables.length; i++) {
                    mappings.put(variables[i], resolveType(arguments[i], mappings));
                }
                current = rawSuperclass;
            } else {
                current = current.getSuperclass();
            }
        }
        Type resolved = resolveType(field.getGenericType(), mappings);
        if (resolved instanceof Class<?> rawType) {
            return rawType;
        }
        if (resolved instanceof ParameterizedType parameterizedType
                && parameterizedType.getRawType() instanceof Class<?> rawType) {
            return rawType;
        }
        return field.getType();
    }

    private static Type[] resolveTypeArguments(Class<?> clazz, Class<?> targetClass, Map<TypeVariable<?>, Type> mappings) {
        for (Type type : clazz.getGenericInterfaces()) {
            Type[] resolved = resolveInterface(type, targetClass, mappings);
            if (resolved != null) {
                return resolved;
            }
        }
        Type superclass = clazz.getGenericSuperclass();
        if (superclass != null) {
            return resolveInterface(superclass, targetClass, mappings);
        }
        return null;
    }

    private static Type[] resolveInterface(Type type, Class<?> targetClass, Map<TypeVariable<?>, Type> parentMappings) {
        if (!(type instanceof ParameterizedType parameterizedType)
                || !(parameterizedType.getRawType() instanceof Class<?> rawType)
                || !targetClass.isAssignableFrom(rawType)) {
            if (type instanceof Class<?> rawType && targetClass.isAssignableFrom(rawType)) {
                return resolveTypeArguments(rawType, targetClass, parentMappings);
            }
            return null;
        }
        Type[] arguments = parameterizedType.getActualTypeArguments();
        Type[] resolvedArguments = new Type[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            resolvedArguments[i] = resolveType(arguments[i], parentMappings);
        }
        if (rawType == targetClass) {
            return resolvedArguments;
        }
        Map<TypeVariable<?>, Type> mappings = new HashMap<>(parentMappings);
        TypeVariable<?>[] variables = rawType.getTypeParameters();
        for (int i = 0; i < variables.length; i++) {
            mappings.put(variables[i], resolvedArguments[i]);
        }
        return resolveTypeArguments(rawType, targetClass, mappings);
    }

    private static Type resolveType(Type type, Map<TypeVariable<?>, Type> mappings) {
        Type current = type;
        while (current instanceof TypeVariable<?> variable && mappings.containsKey(variable)) {
            Type resolved = mappings.get(variable);
            if (resolved == current) {
                break;
            }
            current = resolved;
        }
        return current;
    }

}
